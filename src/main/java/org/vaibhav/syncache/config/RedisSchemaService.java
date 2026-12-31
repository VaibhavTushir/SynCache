package org.vaibhav.syncache.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.exceptions.JedisDataException;
import redis.clients.jedis.search.FTCreateParams;
import redis.clients.jedis.search.IndexDataType;
import redis.clients.jedis.search.schemafields.NumericField;
import redis.clients.jedis.search.schemafields.SchemaField;
import redis.clients.jedis.search.schemafields.TextField;
import redis.clients.jedis.search.schemafields.VectorField;

import java.util.Map;

@Configuration
public class RedisSchemaService {

    private static final Logger log = LoggerFactory.getLogger(RedisSchemaService.class);
    private final JedisPooled jedis;

    public static final String CACHE_INDEX = "idx:semantic_cache";
    public static final String CACHE_PREFIX = "cache:";

    public RedisSchemaService(JedisPooled jedis) {
        this.jedis = jedis;
    }

    @PostConstruct
    public void initSchema() {
        try {
            jedis.ftInfo(CACHE_INDEX);
            log.info("Redis index '{}' already exists. Skipping creation.", CACHE_INDEX);
        } catch (JedisDataException e) {
            if (e.getMessage().toLowerCase().contains("unknown index name")) {
                log.info("Creating Redis HNSW index: {}", CACHE_INDEX);
                createIndex();
            } else {
                throw e;
            }
        }
    }

    private void createIndex() {
        // 1. Define text fields individually
        SchemaField standaloneQuery = TextField.of("$.standalone_query").as("standalone_query").weight(1.0);
        SchemaField cachedResponse = TextField.of("$.cached_response").as("cached_response").weight(1.0);

        // 2. Use the Builder pattern required by Jedis 5.x for vectors
        SchemaField queryVector = VectorField.builder()
                .fieldName("$.query_vector")
                .algorithm(VectorField.VectorAlgorithm.HNSW)
                .attributes(
                        Map.of(
                                "TYPE", "FLOAT32",
                                "DIM", 768,
                                "DISTANCE_METRIC", "COSINE"
                        )
                )
                .as("query_vector")
                .build();

        // 3. Define sortable numeric fields for LFU eviction and recency sorting
        SchemaField lfuCount = NumericField.of("$.lfu_count").as("lfu_count").sortable();
        SchemaField createdAt = NumericField.of("$.created_at").as("created_at").sortable();

        // 4. Use FTCreateParams (Replaces IndexOptions and IndexDefinition in Jedis 5)
        FTCreateParams params = FTCreateParams.createParams()
                .on(IndexDataType.JSON)
                .addPrefix(CACHE_PREFIX);

        // 5. ftCreate now perfectly accepts the params and the varargs
        jedis.ftCreate(CACHE_INDEX, params, standaloneQuery, cachedResponse, queryVector, lfuCount, createdAt);

        log.info("Successfully created Semantic Cache Index!");
    }
}