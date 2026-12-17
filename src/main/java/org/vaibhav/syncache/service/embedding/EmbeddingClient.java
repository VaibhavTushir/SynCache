package org.vaibhav.syncache.service.embedding;

public interface EmbeddingClient {
    float[] embed(String text);
}