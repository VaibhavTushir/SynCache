package org.vaibhav.syncache.service.readpath;

import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;
import org.vaibhav.syncache.config.RedisSchemaService;
import org.vaibhav.syncache.config.SynCacheProperties;
import org.vaibhav.syncache.model.SearchHit;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.search.Document;
import redis.clients.jedis.search.Query;
import redis.clients.jedis.search.SearchResult;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

@Service
public class HybridSearchService {

    private final JedisPooled jedis;
    private final SynCacheProperties properties;

    public HybridSearchService(JedisPooled jedis, SynCacheProperties properties) {
        this.jedis = jedis;
        this.properties = properties;
    }

    public List<SearchHit> search(String standaloneQuery, float[] queryVector, int topK) {
        int candidatePool = properties.getSearch().getCandidatePool();
        int rrfK = properties.getSearch().getRrfK();

        List<Document> denseDocs = runDenseHNSW(queryVector, candidatePool);
        List<Document> sparseDocs = runSparseBm25(standaloneQuery, candidatePool);

        Map<String, SearchHit> fused = createFused(denseDocs, rrfK);

        // 2. Fuse BM25 sparse hits via RRF
        for (int i = 0; i < sparseDocs.size(); i++) {
            Document doc = sparseDocs.get(i);
            String id = doc.getId();
            double rrfAdd = 1.0 / (rrfK + (i + 1));

            fused.compute(id, (k, existing) -> {
                if (existing != null) {
                    return new SearchHit(
                            existing.id(),
                            existing.standaloneQuery(),
                            existing.cachedResponse(),
                            existing.cosineSimilarity(),
                            existing.rrfScore() + rrfAdd
                    );
                }
                return new SearchHit(
                        id,
                        doc.getString("standalone_query"),
                        doc.getString("cached_response"),
                        0.0, // Matched lexically via BM25, outside dense top-K
                        rrfAdd
                );
            });
        }

        return fused.values().stream()
                .sorted(Comparator.comparingDouble(SearchHit::rrfScore).reversed())
                .limit(topK)
                .toList();
    }

    private @NonNull Map<String, SearchHit> createFused(List<Document> denseDocs, int rrfK) {
        Map<String, SearchHit> fused = new HashMap<>();

        // 1. Score HNSW dense hits (Cosine similarity = 1.0 - cosine_distance)
        for (int i = 0; i < denseDocs.size(); i++) {
            Document doc = denseDocs.get(i);
            String id = doc.getId();
            double distance = parseDoubleSafe(doc.getString("vector_distance"));
            double similarity = Math.max(0.0, 1.0 - distance);
            double rrf = 1.0 / (rrfK + (i + 1));

            fused.put(id, new SearchHit(
                    id,
                    doc.getString("standalone_query"),
                    doc.getString("cached_response"),
                    similarity,
                    rrf
            ));
        }
        return fused;
    }

    private List<Document> runDenseHNSW(float[] vector, int k) {
        Query query = new Query("*=>[KNN $K @query_vector $BLOB AS vector_distance]")
                .addParam("K", k)
                .addParam("BLOB", floatArrayToLittleEndianBytes(vector))
                .returnFields("standalone_query", "cached_response", "vector_distance")
                .setSortBy("vector_distance", true)
                .limit(0, k)
                .dialect(2);

        SearchResult result = jedis.ftSearch(RedisSchemaService.CACHE_INDEX, query);
        return result.getDocuments();
    }

    private List<Document> runSparseBm25(String rawQuery, int k) {
        String sanitized = sanitizeForRediSearch(rawQuery);
        if (sanitized.isBlank()) {
            return List.of();
        }
        // OR-join terms so partial lexical matches still rank via BM25
        String bm25Query = String.join(" | ", sanitized.split("\\s+"));
        Query query = new Query(bm25Query)
                .setScorer("BM25")
                .returnFields("standalone_query", "cached_response")
                .limit(0, k)
                .dialect(2);

        try {
            SearchResult result = jedis.ftSearch(RedisSchemaService.CACHE_INDEX, query);
            return result.getDocuments();
        } catch (Exception e) {
            return List.of();
        }
    }

    // RediSearch FLOAT32 vector parameters require little-endian byte order
    public static byte[] floatArrayToLittleEndianBytes(float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (float v : vector) {
            buffer.putFloat(v);
        }
        return buffer.array();
    }

    private String sanitizeForRediSearch(String input) {
        return input.replaceAll("[^a-zA-Z0-9\\s]", " ").trim();
    }

    private double parseDoubleSafe(String val) {
        if (val == null) return 1.0;
        try {
            return Double.parseDouble(val);
        } catch (NumberFormatException e) {
            return 1.0;
        }
    }
}