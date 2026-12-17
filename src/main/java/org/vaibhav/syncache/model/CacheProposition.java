package org.vaibhav.syncache.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CacheProposition(
        @JsonProperty("id") String id,
        @JsonProperty("standalone_query") String standaloneQuery,
        @JsonProperty("cached_response") String cachedResponse,
        @JsonProperty("query_vector") float[] queryVector,
        @JsonProperty("lfu_count") long lfuCount,
        @JsonProperty("created_at") long createdAt
) {}