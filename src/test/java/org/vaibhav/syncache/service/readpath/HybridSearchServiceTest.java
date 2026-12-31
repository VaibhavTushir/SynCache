package org.vaibhav.syncache.service.readpath;

import org.junit.jupiter.api.Test;
import org.vaibhav.syncache.config.RedisSchemaService;
import org.vaibhav.syncache.config.SynCacheProperties;
import org.vaibhav.syncache.model.SearchHit;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.search.Document;
import redis.clients.jedis.search.Query;
import redis.clients.jedis.search.SearchResult;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HybridSearchServiceTest {

    @Test
    void floatArrayToLittleEndianBytes_encodesExactBytes() {
        float[] input = {1.0f, -2.5f, 0.25f};
        byte[] actual = HybridSearchService.floatArrayToLittleEndianBytes(input);

        ByteBuffer expected = ByteBuffer.allocate(input.length * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (float v : input) {
            expected.putFloat(v);
        }

        assertArrayEquals(expected.array(), actual);
    }

    @Test
    void search_fusesDenseAndSparseWithRrfAndRespectsTopK() {
        JedisPooled jedis = mock(JedisPooled.class);
        SynCacheProperties properties = new SynCacheProperties();
        HybridSearchService service = new HybridSearchService(jedis, properties);

        SearchResult denseResult = mock(SearchResult.class);
        Document docA = new Document("cache:a", Map.of(
                "standalone_query", "Who created Git?",
                "cached_response", "Linus Torvalds created Git.",
                "vector_distance", "0.10"
        ));
        Document docB = new Document("cache:b", Map.of(
                "standalone_query", "Who created Python?",
                "cached_response", "Guido van Rossum created Python.",
                "vector_distance", "0.20"
        ));
        when(denseResult.getDocuments()).thenReturn(List.of(docB, docA));

        SearchResult sparseResult = mock(SearchResult.class);
        Document docASparse = new Document("cache:a", Map.of(
                "standalone_query", "Who created Git?",
                "cached_response", "Linus Torvalds created Git."
        ));
        Document docCSparse = new Document("cache:c", Map.of(
                "standalone_query", "Default port for HTTPS?",
                "cached_response", "HTTPS uses port 443."
        ));
        when(sparseResult.getDocuments()).thenReturn(List.of(docASparse, docCSparse));

        when(jedis.ftSearch(eq(RedisSchemaService.CACHE_INDEX), any(Query.class)))
                .thenReturn(denseResult, sparseResult);

        List<SearchHit> hits = service.search("Who created Git?", new float[]{0.1f, 0.2f}, 2);

        assertEquals(2, hits.size());
        // cache:a appears in both dense (#2) and sparse (#1), so it wins RRF
        assertEquals("cache:a", hits.get(0).id());
        assertEquals(0.90, hits.get(0).cosineSimilarity(), 1e-6);
        assertEquals((1.0 / 62.0) + (1.0 / 61.0), hits.get(0).rrfScore(), 1e-9);

        // cache:b is dense #1 (1/61), beating sparse #2 (1/62)
        assertEquals("cache:b", hits.get(1).id());
        assertEquals(0.80, hits.get(1).cosineSimilarity(), 1e-6);
        assertEquals(1.0 / 61.0, hits.get(1).rrfScore(), 1e-9);
    }

    @Test
    void search_assignsZeroCosineSimilarityToBm25OnlyHits() {
        JedisPooled jedis = mock(JedisPooled.class);
        HybridSearchService service = new HybridSearchService(jedis, new SynCacheProperties());

        SearchResult denseResult = mock(SearchResult.class);
        when(denseResult.getDocuments()).thenReturn(List.of());

        SearchResult sparseResult = mock(SearchResult.class);
        Document docC = new Document("cache:c", Map.of(
                "standalone_query", "Vacuum cleaner B123?",
                "cached_response", "Press the red button."
        ));
        when(sparseResult.getDocuments()).thenReturn(List.of(docC));

        when(jedis.ftSearch(eq(RedisSchemaService.CACHE_INDEX), any(Query.class)))
                .thenReturn(denseResult, sparseResult);

        List<SearchHit> hits = service.search("vacuum cleaner B123", new float[]{0.1f}, 4);

        assertEquals(1, hits.size());
        assertEquals("cache:c", hits.getFirst().id());
        assertEquals(0.0, hits.getFirst().cosineSimilarity(), 1e-9);
        assertEquals(1.0 / 61.0, hits.getFirst().rrfScore(), 1e-9);
    }
}
