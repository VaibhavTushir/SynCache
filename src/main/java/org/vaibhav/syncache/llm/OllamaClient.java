package org.vaibhav.syncache.llm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.vaibhav.syncache.model.LlmResult;
import org.vaibhav.syncache.model.OllamaRequest;
import org.vaibhav.syncache.model.OllamaResponse;

@Service
public class OllamaClient {

    private final RestClient restClient;
    private final String modelName;

    public OllamaClient(
            @Value("${syncache.ollama.base-url}") String baseUrl,
            @Value("${syncache.models.synthesizer}") String modelName) {

        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        this.modelName = modelName;
    }

    public LlmResult generateFactualResponse(String prompt) {
        OllamaRequest request = new OllamaRequest(modelName, prompt, false);

        long startTime = System.currentTimeMillis();

        OllamaResponse response = restClient.post()
                .uri("/api/generate")
                .body(request)
                .retrieve()
                .body(OllamaResponse.class);

        long endTime = System.currentTimeMillis();
        long latencyMs = endTime - startTime;

        String responseText = response != null && response.response() != null
                ? response.response()
                : "Error: No response from edge model.";

        return new LlmResult(responseText, latencyMs);
    }
}