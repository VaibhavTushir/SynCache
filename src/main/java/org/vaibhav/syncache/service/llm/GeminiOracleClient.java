package org.vaibhav.syncache.service.llm;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

@Service("oracleLlmClient")
public class GeminiOracleClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiOracleClient.class);
    private static final int MAX_RETRY_ATTEMPTS = 4;
    private static final long INITIAL_BACKOFF_MS = 1_000L;

    private final RestClient restClient;
    private final String apiKey;

    public GeminiOracleClient(@Value("${syncache.oracle.gemini.api-key}") String apiKey) {
        this.apiKey = apiKey;
        this.restClient = RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com/v1beta")
                .build();
    }

    private static @NonNull Map<String, Object> getBody(LlmRequest request) {
        Map<String, Object> generationConfig = new HashMap<>();
        generationConfig.put("temperature", request.temperature());
        if (request.maxTokens() != null) {
            generationConfig.put("maxOutputTokens", request.maxTokens());
        }
        if (request.jsonMode()) {
            generationConfig.put("responseMimeType", "application/json");
        }

        return Map.of(
                "system_instruction", Map.of(
                        "parts", List.of(Map.of("text", request.systemPrompt()))
                ),
                "contents", List.of(
                        Map.of(
                                "role", "user",
                                "parts", List.of(Map.of("text", request.userPrompt()))
                        )
                ),
                "generationConfig", generationConfig
        );
    }

    @Override
    public String generate(LlmRequest request) {
        Map<String, Object> body = getBody(request);

        GeminiResponse response = executeWithRetry(() -> restClient.post()
                .uri("/models/{model}:generateContent", request.model())
                .header("x-goog-api-key", apiKey)
                .body(body)
                .retrieve()
                .body(GeminiResponse.class));

        if (response == null
                || response.candidates() == null
                || response.candidates().isEmpty()
                || response.candidates().getFirst().content() == null
                || response.candidates().getFirst().content().parts() == null
                || response.candidates().getFirst().content().parts().isEmpty()
                || response.candidates().getFirst().content().parts().getFirst().text() == null) {
            throw new RuntimeException("Empty response from Gemini Oracle model: " + request.model());
        }

        return response.candidates().getFirst().content().parts().getFirst().text().trim();
    }

    private <T> T executeWithRetry(Supplier<T> requestCall) {
        long backoffMs = INITIAL_BACKOFF_MS;

        for (int attempt = 1; attempt < MAX_RETRY_ATTEMPTS; attempt++) {
            try {
                return requestCall.get();
            } catch (HttpServerErrorException.ServiceUnavailable
                     | HttpClientErrorException.TooManyRequests ex) {
                log.warn("[ORACLE] Transient {} on attempt {}/{}; retrying in {} ms",
                        ex.getStatusCode(), attempt, MAX_RETRY_ATTEMPTS, backoffMs);
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw ex;
                }
                backoffMs *= 2;
            }
        }
        return requestCall.get();
    }

    private record GeminiResponse(List<Candidate> candidates) {
    }

    private record Candidate(Content content) {
    }

    private record Content(List<Part> parts) {
    }

    private record Part(String text) {
    }
}