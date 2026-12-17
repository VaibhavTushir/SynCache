package org.vaibhav.syncache.service.embedding;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Service
public class OllamaEmbeddingClient implements EmbeddingClient {

    private final RestClient restClient;
    private final String model;

    public OllamaEmbeddingClient(
            @Value("${syncache.ollama.base-url}") String baseUrl,
            @Value("${syncache.models.embedder}") String model
    ) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        this.model = model;
    }

    @Override
    public float[] embed(String text) {
        var requestBody = Map.of(
                "model", model,
                "input", text
        );

        OllamaEmbedResponse response = restClient.post()
                .uri("/api/embed")
                .body(requestBody)
                .retrieve()
                .body(OllamaEmbedResponse.class);

        if (response == null || response.embeddings() == null || response.embeddings().isEmpty()) {
            throw new RuntimeException("Failed to generate embedding from Ollama");
        }
        return response.embeddings().getFirst();
    }

    private record OllamaEmbedResponse(List<float[]> embeddings) {}
}