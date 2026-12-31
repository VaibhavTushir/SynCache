package org.vaibhav.syncache.service.writepath;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.vaibhav.syncache.config.RedisSchemaService;
import org.vaibhav.syncache.config.SynCacheProperties;
import org.vaibhav.syncache.model.LibrarianTask;
import org.vaibhav.syncache.service.embedding.EmbeddingClient;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.json.Path2;
import redis.clients.jedis.search.Document;
import redis.clients.jedis.search.Query;
import redis.clients.jedis.search.SearchResult;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AsyncLibrarianWorkerTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void processTask_tier1ExactDedupIncrementsLfuWithoutInsert() {
        JedisPooled jedis = mock(JedisPooled.class);
        LlmClient llmClient = mock(LlmClient.class);
        EmbeddingClient embeddingClient = mock(EmbeddingClient.class);
        SynCacheProperties props = new SynCacheProperties();

        when(llmClient.generate(any(LlmRequest.class))).thenReturn(
                "{\"propositions\":[{\"standalone_query\":\"Who created Git?\",\"cached_response\":\"Linus Torvalds created Git.\"}]}"
        );
        when(embeddingClient.embed(anyString())).thenReturn(new float[]{0.1f, 0.2f});

        SearchResult nearest = mock(SearchResult.class);
        Document existing = new Document("cache:existing", Map.of(
                "vector_distance", "0.01", // cos = 0.99 >= 0.98
                "cached_response", "Linus Torvalds created Git."
        ));
        when(nearest.getDocuments()).thenReturn(List.of(existing));
        when(jedis.ftSearch(eq(RedisSchemaService.CACHE_INDEX), any(Query.class))).thenReturn(nearest);

        AsyncLibrarianWorker worker = new AsyncLibrarianWorker(jedis, llmClient, embeddingClient, jsonMapper, props, "qwen2.5:3b-instruct");
        worker.processTask(new LibrarianTask("Who created Git?", "Linus Torvalds created Git."));

        verify(jedis).jsonNumIncrBy("cache:existing", new Path2("$.lfu_count"), 1);
        verify(jedis, never()).jsonSet(anyString(), any(Path2.class), anyString());
    }

    @Test
    void processTask_tier2MergeUpdatesContentAndIncrementsLfu() {
        JedisPooled jedis = mock(JedisPooled.class);
        LlmClient llmClient = mock(LlmClient.class);
        EmbeddingClient embeddingClient = mock(EmbeddingClient.class);
        SynCacheProperties props = new SynCacheProperties();

        when(llmClient.generate(any(LlmRequest.class)))
                .thenReturn("{\"propositions\":[{\"standalone_query\":\"Who created Git?\",\"cached_response\":\"Linus Torvalds created Git in 2005.\"}]}")
                .thenReturn("Linus Torvalds created Git in 2005 for Linux kernel development.");
        when(embeddingClient.embed(anyString())).thenReturn(new float[]{0.1f, 0.2f});

        SearchResult nearest = mock(SearchResult.class);
        Document existing = new Document("cache:merge", Map.of(
                "vector_distance", "0.03", // cos = 0.97 in [0.95, 0.98)
                "cached_response", "Linus Torvalds created Git for Linux kernel development."
        ));
        when(nearest.getDocuments()).thenReturn(List.of(existing));
        when(jedis.ftSearch(eq(RedisSchemaService.CACHE_INDEX), any(Query.class))).thenReturn(nearest);

        AsyncLibrarianWorker worker = new AsyncLibrarianWorker(jedis, llmClient, embeddingClient, jsonMapper, props, "qwen2.5:3b-instruct");
        worker.processTask(new LibrarianTask("Who created Git?", "Linus Torvalds created Git in 2005."));

        verify(jedis).jsonSet(
                eq("cache:merge"),
                eq(new Path2("$.cached_response")),
                eq("\"Linus Torvalds created Git in 2005 for Linux kernel development.\"")
        );
        verify(jedis).jsonNumIncrBy("cache:merge", new Path2("$.lfu_count"), 1);
    }

    @Test
    void processTask_tier3InsertOnMissAndFallsBackOnMalformedJson() {
        JedisPooled jedis = mock(JedisPooled.class);
        LlmClient llmClient = mock(LlmClient.class);
        EmbeddingClient embeddingClient = mock(EmbeddingClient.class);
        SynCacheProperties props = new SynCacheProperties();
        props.getCache().setMaxEntries(0); // disable eviction query for this test

        when(llmClient.generate(any(LlmRequest.class))).thenReturn("not valid json");
        when(embeddingClient.embed(anyString())).thenReturn(new float[]{0.1f, 0.2f});

        SearchResult empty = mock(SearchResult.class);
        when(empty.getDocuments()).thenReturn(List.of());
        when(jedis.ftSearch(eq(RedisSchemaService.CACHE_INDEX), any(Query.class))).thenReturn(empty);

        AsyncLibrarianWorker worker = new AsyncLibrarianWorker(jedis, llmClient, embeddingClient, jsonMapper, props, "qwen2.5:3b-instruct");
        worker.processTask(new LibrarianTask("Raw question?", "Raw Oracle answer."));

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(jedis).jsonSet(anyString(), eq(Path2.ROOT_PATH), jsonCaptor.capture());
        assertTrue(jsonCaptor.getValue().contains("Raw question?"));
        assertTrue(jsonCaptor.getValue().contains("Raw Oracle answer."));
    }

    @Test
    void incrementLfu_incrementsEachValidKeyAndSkipsBlank() {
        JedisPooled jedis = mock(JedisPooled.class);
        AsyncLibrarianWorker worker = new AsyncLibrarianWorker(
                jedis, mock(LlmClient.class), mock(EmbeddingClient.class), jsonMapper, new SynCacheProperties(), "qwen2.5:3b-instruct"
        );

        worker.incrementLfu(Arrays.asList("cache:1", "   ", null, "cache:2"));

        verify(jedis).jsonNumIncrBy("cache:1", new Path2("$.lfu_count"), 1);
        verify(jedis).jsonNumIncrBy("cache:2", new Path2("$.lfu_count"), 1);
    }

    @Test
    void evictLfuIfNeeded_evictsLowestKeysWhenOverCapacity() {
        JedisPooled jedis = mock(JedisPooled.class);
        SynCacheProperties props = new SynCacheProperties();
        props.getCache().setMaxEntries(10);

        SearchResult countResult = mock(SearchResult.class);
        when(countResult.getTotalResults()).thenReturn(12L);

        SearchResult lowestResult = mock(SearchResult.class);
        Document d1 = new Document("cache:old1", Map.of("lfu_count", "1"));
        Document d2 = new Document("cache:old2", Map.of("lfu_count", "1"));
        when(lowestResult.getDocuments()).thenReturn(List.of(d1, d2));

        when(jedis.ftSearch(eq(RedisSchemaService.CACHE_INDEX), any(Query.class)))
                .thenReturn(countResult, lowestResult);

        AsyncLibrarianWorker worker = new AsyncLibrarianWorker(
                jedis, mock(LlmClient.class), mock(EmbeddingClient.class), jsonMapper, props, "qwen2.5:3b-instruct"
        );

        int evicted = worker.evictLfuIfNeeded();

        assertEquals(2, evicted);
        verify(jedis).del("cache:old1", "cache:old2");
    }

    @Test
    void evictLfuIfNeeded_doesNothingWhenAtOrUnderCapacityOrDisabled() {
        JedisPooled jedis = mock(JedisPooled.class);
        SynCacheProperties props = new SynCacheProperties();
        props.getCache().setMaxEntries(10);

        SearchResult countResult = mock(SearchResult.class);
        when(countResult.getTotalResults()).thenReturn(10L);
        when(jedis.ftSearch(eq(RedisSchemaService.CACHE_INDEX), any(Query.class))).thenReturn(countResult);

        AsyncLibrarianWorker worker = new AsyncLibrarianWorker(
                jedis, mock(LlmClient.class), mock(EmbeddingClient.class), jsonMapper, props, "qwen2.5:3b-instruct"
        );

        assertEquals(0, worker.evictLfuIfNeeded());
        verify(jedis, never()).del(any(String[].class));

        props.getCache().setMaxEntries(0);
        assertEquals(0, worker.evictLfuIfNeeded());
    }
}
