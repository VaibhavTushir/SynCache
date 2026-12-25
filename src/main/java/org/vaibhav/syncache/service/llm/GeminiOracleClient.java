package org.vaibhav.syncache.service.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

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

        return extractAnswerText(response, request.model());
    }

    String extractAnswerText(GeminiResponse response, String model) {
        if (response == null || response.candidates() == null || response.candidates().isEmpty()) {
            throw new RuntimeException("Empty response from Gemini Oracle model: " + model);
        }

        Candidate candidate = response.candidates().getFirst();
        if (candidate.finishReason() != null && !"STOP".equalsIgnoreCase(candidate.finishReason())) {
            log.warn("[ORACLE] Gemini model '{}' finished with non-STOP finishReason={}", model, candidate.finishReason());
        }

        if (candidate.content() == null
                || candidate.content().parts() == null
                || candidate.content().parts().isEmpty()) {
            throw new RuntimeException("Empty response from Gemini Oracle model: " + model);
        }

        String assembled = candidate.content().parts().stream()
                .filter(p -> p != null && !Boolean.TRUE.equals(p.thought()) && p.text() != null)
                .map(Part::text)
                .collect(Collectors.joining())
                .trim();

        if (assembled.isEmpty()) {
            throw new RuntimeException("Empty response from Gemini Oracle model: " + model);
        }
        return assembled;
    }

    private <T> T executeWithRetry(Supplier<T> requestCall) {
        return executeWithRetry(requestCall, INITIAL_BACKOFF_MS);
    }

    <T> T executeWithRetry(Supplier<T> requestCall, long initialBackoffMs) {
        long backoffMs = initialBackoffMs;

        for (int attempt = 1; attempt < MAX_RETRY_ATTEMPTS; attempt++) {
            try {
                return requestCall.get();
            } catch (HttpStatusCodeException ex) {
                if (!isRetryableStatus(ex.getStatusCode().value())) {
                    throw ex;
                }
                log.warn("[ORACLE] Transient {} on attempt {}/{}; retrying in {} ms",
                        ex.getStatusCode(), attempt, MAX_RETRY_ATTEMPTS, backoffMs);
                if (backoffMs > 0) {
                    try {
                        Thread.sleep(backoffMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw ex;
                    }
                }
                backoffMs *= 2;
            }
        }
        return requestCall.get();
    }

    private static boolean isRetryableStatus(int statusCode) {
        return statusCode == 429
                || statusCode == 500
                || statusCode == 502
                || statusCode == 503
                || statusCode == 504;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GeminiResponse(List<Candidate> candidates) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Candidate(Content content, String finishReason) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Content(List<Part> parts) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Part(String text, Boolean thought) {
    }
}