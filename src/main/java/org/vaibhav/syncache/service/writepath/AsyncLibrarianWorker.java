package org.vaibhav.syncache.service.writepath;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.vaibhav.syncache.config.RedisSchemaService;
import org.vaibhav.syncache.config.SynCacheProperties;
import org.vaibhav.syncache.model.CacheProposition;
import org.vaibhav.syncache.model.LibrarianTask;
import org.vaibhav.syncache.service.embedding.EmbeddingClient;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;
import org.vaibhav.syncache.service.readpath.HybridSearchService;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.json.Path2;
import redis.clients.jedis.search.Document;
import redis.clients.jedis.search.Query;
import redis.clients.jedis.search.SearchResult;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class AsyncLibrarianWorker {

    private static final Logger log = LoggerFactory.getLogger(AsyncLibrarianWorker.class);
    private static final String QUEUE_KEY = "queue:librarian";
    private static final String CACHE_KEY_PREFIX = "cache:";

    private final JedisPooled jedis;
    private final LlmClient llmClient;
    private final EmbeddingClient embeddingClient;
    private final JsonMapper jsonMapper;
    private final SynCacheProperties properties;
    private final String librarianModel;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread workerThread;

    public AsyncLibrarianWorker(
            JedisPooled jedis,
            LlmClient llmClient,
            EmbeddingClient embeddingClient,
            JsonMapper jsonMapper,
            SynCacheProperties properties,
            @Value("${syncache.models.librarian}") String librarianModel
    ) {
        this.jedis = jedis;
        this.llmClient = llmClient;
        this.embeddingClient = embeddingClient;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
        this.librarianModel = librarianModel;
    }

    /**
     * Non-blocking O(1) push called by SynCacheOrchestrator on Oracle routes.
     */
    public void enqueue(String standaloneQuery, String oracleAnswer) {
        if (standaloneQuery == null || standaloneQuery.isBlank()
                || oracleAnswer == null || oracleAnswer.isBlank()) {
            return;
        }
        String payload = jsonMapper.writeValueAsString(new LibrarianTask(standaloneQuery, oracleAnswer));
        jedis.lpush(QUEUE_KEY, payload);
        log.info("[LIBRARIAN][ENQUEUE] Pushed task to '{}' for query: \"{}\"", QUEUE_KEY, standaloneQuery);
    }

    /**
     * Non-blocking read-path LFU increment executed on a Java 21 virtual thread.
     */
    public void incrementLfuAsync(List<String> cacheKeys) {
        if (cacheKeys == null || cacheKeys.isEmpty()) {
            return;
        }
        List<String> keys = List.copyOf(cacheKeys);
        Thread.ofVirtual()
                .name("syncache-lfu-inc")
                .start(() -> incrementLfu(keys));
    }

    void incrementLfu(List<String> cacheKeys) {
        for (String key : cacheKeys) {
            if (key == null || key.isBlank()) {
                continue;
            }
            try {
                jedis.jsonNumIncrBy(key, new Path2("$.lfu_count"), 1);
            } catch (Exception e) {
                log.warn("[LIBRARIAN][LFU-INC] Failed to increment lfu_count on '{}': {}", key, e.getMessage());
            }
        }
    }

    @PostConstruct
    public void startWorker() {
        running.set(true);
        workerThread = Thread.ofVirtual()
                .name("syncache-librarian-vt")
                .start(this::pollLoop);
        log.info("[LIBRARIAN] Started Java 21 Virtual Thread worker listening on '{}'", QUEUE_KEY);
    }

    @PreDestroy
    public void stopWorker() {
        running.set(false);
        if (workerThread != null) {
            workerThread.interrupt();
        }
        log.info("[LIBRARIAN] Stopped Virtual Thread worker");
    }

    @SuppressWarnings("BusyWait")
    private void pollLoop() {
        while (running.get()) {
            try {
                // 1-second blocking pop stays safely under the 2000ms Redis socket timeout
                List<String> popped = jedis.brpop(1, QUEUE_KEY);
                if (popped == null || popped.size() < 2) {
                    continue;
                }
                String payload = popped.get(1);
                LibrarianTask task = jsonMapper.readValue(payload, LibrarianTask.class);
                processTask(task);
            } catch (Exception e) {
                if (!running.get()) {
                    break;
                }
                log.error("[LIBRARIAN] Error processing queue item: {}", e.getMessage(), e);
                try {
                    Thread.sleep(500);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    void processTask(LibrarianTask task) {
        long startNs = System.nanoTime();
        log.info("[LIBRARIAN][START] Distilling Oracle response for: \"{}\"", task.standaloneQuery());

        List<ExtractedProposition> propositions = distillPropositions(task);
        log.info("[LIBRARIAN][DISTILLED] Extracted {} atomic proposition(s)", propositions.size());

        int inserted = 0;
        int merged = 0;
        int deduped = 0;

        double exactDedupThreshold = properties.getLibrarian().getExactDedupThreshold();
        double mergeThreshold = properties.getLibrarian().getMergeThreshold();

        for (ExtractedProposition prop : propositions) {
            if (prop.standaloneQuery() == null || prop.standaloneQuery().isBlank()
                    || prop.cachedResponse() == null || prop.cachedResponse().isBlank()) {
                continue;
            }

            float[] vector = embeddingClient.embed(prop.standaloneQuery());
            NearDuplicate match = findNearestMatch(vector, mergeThreshold);

            if (match != null && match.similarity() >= exactDedupThreshold) {
                // Tier 1 (>= exactDedupThreshold): Pure duplicate -> 0ms LFU increment only
                jedis.jsonNumIncrBy(match.key(), new Path2("$.lfu_count"), 1);
                deduped++;
                log.info("[LIBRARIAN][DEDUP-LFU] cos={} >= {} on '{}' -> lfu_count++ | Q=\"{}\"",
                        String.format(Locale.US, "%.4f", match.similarity()), exactDedupThreshold, match.key(), prop.standaloneQuery());

            } else if (match != null && match.similarity() >= mergeThreshold) {
                // Tier 2 (0.95 - 0.98): Merge extra details if present + LFU increment
                String mergedResponse = mergeResponses(
                        prop.standaloneQuery(),
                        match.cachedResponse(),
                        prop.cachedResponse()
                );

                if (!mergedResponse.equals(match.cachedResponse())) {
                    jedis.jsonSet(
                            match.key(),
                            new Path2("$.cached_response"),
                            jsonMapper.writeValueAsString(mergedResponse)
                    );
                    log.info("[LIBRARIAN][MERGE-CONTENT] cos={} on '{}' | old=\"{}\" | new=\"{}\" | merged=\"{}\"",
                            String.format(Locale.US, "%.4f", match.similarity()),
                            match.key(), match.cachedResponse(), prop.cachedResponse(), mergedResponse);
                }

                jedis.jsonNumIncrBy(match.key(), new Path2("$.lfu_count"), 1);
                merged++;
                log.info("[LIBRARIAN][MERGE-LFU] cos={} on '{}' -> lfu_count++ | Q=\"{}\"",
                        String.format(Locale.US, "%.4f", match.similarity()), match.key(), prop.standaloneQuery());

            } else {
                // Tier 3 (< 0.95): Distinct fact -> Insert new cache entry
                String id = CACHE_KEY_PREFIX + UUID.randomUUID();
                CacheProposition cacheEntry = new CacheProposition(
                        id,
                        prop.standaloneQuery(),
                        prop.cachedResponse(),
                        vector,
                        1,
                        System.currentTimeMillis()
                );
                String json = jsonMapper.writeValueAsString(cacheEntry);
                jedis.jsonSet(id, Path2.ROOT_PATH, json);
                inserted++;
                log.info("[LIBRARIAN][INSERT] Stored '{}' | Q=\"{}\" | A=\"{}\"",
                        id, prop.standaloneQuery(), prop.cachedResponse());
            }
        }

        if (inserted > 0) {
            evictLfuIfNeeded();
        }

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000;
        log.info("[LIBRARIAN][DONE] Completed in {} ms (inserted={}, merged={}, deduped={})",
                elapsedMs, inserted, merged, deduped);
    }

    int evictLfuIfNeeded() {
        long maxEntries = properties.getCache().getMaxEntries();
        if (maxEntries <= 0) {
            return 0;
        }
        try {
            SearchResult countResult = jedis.ftSearch(
                    RedisSchemaService.CACHE_INDEX,
                    new Query("*").limit(0, 0).dialect(2)
            );
            long total = countResult.getTotalResults();
            if (total <= maxEntries) {
                return 0;
            }
            int toEvict = (int) Math.min(total - maxEntries, 100);
            Query evictQuery = new Query("*")
                    .setSortBy("lfu_count", true)
                    .returnFields("lfu_count")
                    .limit(0, toEvict)
                    .dialect(2);
            SearchResult lowest = jedis.ftSearch(RedisSchemaService.CACHE_INDEX, evictQuery);
            String[] keys = lowest.getDocuments().stream()
                    .map(Document::getId)
                    .toArray(String[]::new);
            if (keys.length > 0) {
                jedis.del(keys);
                log.info("[LIBRARIAN][EVICT-LFU] Evicted {} lowest-LFU cache entry(ies) (total={}, max={})",
                        keys.length, total, maxEntries);
            }
            return keys.length;
        } catch (Exception e) {
            log.warn("[LIBRARIAN][EVICT-LFU] LFU eviction check failed: {}", e.getMessage());
            return 0;
        }
    }

    private List<ExtractedProposition> distillPropositions(LibrarianTask task) {
        LlmRequest request = getDistillationRequest(task);

        try {
            String rawJson = llmClient.generate(request);
            DistillationOutput output = jsonMapper.readValue(rawJson, DistillationOutput.class);
            if (output != null && output.propositions() != null && !output.propositions().isEmpty()) {
                return output.propositions();
            }
        } catch (Exception e) {
            log.warn("[LIBRARIAN] JSON distillation parse failed ({}); falling back to raw Q&A pair", e.getMessage());
        }

        return List.of(new ExtractedProposition(task.standaloneQuery(), task.oracleAnswer()));
    }

    private @NonNull LlmRequest getDistillationRequest(LibrarianTask task) {
        String systemPrompt = """
                You are a factual knowledge distiller for a semantic cache.
                Break the Question and Answer into 1 to 4 concise, self-contained atomic facts.
                Each fact must have:
                - "standalone_query": a clear, self-contained question with no ambiguous pronouns.
                - "cached_response": a concise, complete, self-contained factual sentence answering that question (never a bare number, year, or single-word fragment).
                Respond ONLY with valid JSON matching this exact schema:
                {"propositions": [{"standalone_query": "...", "cached_response": "..."}]}
                """;

        String userPrompt = "Question: " + task.standaloneQuery() + "\n\nAnswer: " + task.oracleAnswer();

        return new LlmRequest(
                librarianModel,
                systemPrompt,
                userPrompt,
                0.1,
                512,
                true
        );
    }

    private NearDuplicate findNearestMatch(float[] vector, double mergeThreshold) {
        Query query = new Query("*=>[KNN 1 @query_vector $BLOB AS vector_distance]")
                .addParam("BLOB", HybridSearchService.floatArrayToLittleEndianBytes(vector))
                .returnFields("vector_distance", "cached_response")
                .setSortBy("vector_distance", true)
                .limit(0, 1)
                .dialect(2);

        try {
            SearchResult result = jedis.ftSearch(RedisSchemaService.CACHE_INDEX, query);
            if (result.getDocuments().isEmpty()) {
                return null;
            }
            Document nearest = result.getDocuments().getFirst();
            String distStr = nearest.getString("vector_distance");
            if (distStr == null) {
                return null;
            }
            double cosineSimilarity = Math.max(0.0, 1.0 - Double.parseDouble(distStr));
            if (cosineSimilarity >= mergeThreshold) {
                return new NearDuplicate(nearest.getId(), nearest.getString("cached_response"), cosineSimilarity);
            }
            return null;
        } catch (Exception e) {
            log.warn("[LIBRARIAN] Nearest-match KNN check failed (index may be empty): {}", e.getMessage());
            return null;
        }
    }

    private String mergeResponses(String query, String existingResponse, String newResponse) {
        if (existingResponse == null || existingResponse.isBlank()) {
            return newResponse;
        }
        // 0ms fast-path: skip LLM if new response adds nothing new
        if (existingResponse.equalsIgnoreCase(newResponse)
                || existingResponse.toLowerCase().contains(newResponse.toLowerCase())) {
            return existingResponse;
        }

        String systemPrompt = """
                You are a factual knowledge merger for a semantic cache.
                Merge the Existing Answer and New Answer into a single concise, accurate, non-redundant answer.
                Keep all unique factual details from both. If they conflict, prefer the more specific or newer detail.
                Output ONLY the merged answer text. No preamble.
                """;

        String userPrompt = "Question: " + query
                + "\n\nExisting Answer: " + existingResponse
                + "\n\nNew Answer: " + newResponse;

        try {
            String merged = llmClient.generate(new LlmRequest(
                    librarianModel,
                    systemPrompt,
                    userPrompt,
                    0.1,
                    256,
                    false
            ));
            return (merged != null && !merged.isBlank()) ? merged.trim() : existingResponse;
        } catch (Exception e) {
            log.warn("[LIBRARIAN] Content merge failed ({}); keeping existing response", e.getMessage());
            return existingResponse;
        }
    }

    private record DistillationOutput(List<ExtractedProposition> propositions) {}

    private record ExtractedProposition(
            @JsonProperty("standalone_query") String standaloneQuery,
            @JsonProperty("cached_response") String cachedResponse
    ) {}

    private record NearDuplicate(String key, String cachedResponse, double similarity) {}
}