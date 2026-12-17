package org.vaibhav.syncache.model;

public record SearchHit(
        String id,
        String standaloneQuery,
        String cachedResponse,
        double cosineSimilarity, // 0.0 to 1.0 (derived from 1.0 - HNSW cosine distance)
        double rrfScore          // Combined HNSW + BM25 Reciprocal Rank Fusion score
) {}