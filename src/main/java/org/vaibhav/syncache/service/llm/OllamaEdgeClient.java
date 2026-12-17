    package org.vaibhav.syncache.service.llm;

    import org.springframework.beans.factory.annotation.Value;
    import org.springframework.stereotype.Service;
    import org.springframework.web.client.RestClient;

    import java.util.HashMap;
    import java.util.List;
    import java.util.Map;

    @Service("edgeLlmClient")
    public class OllamaEdgeClient implements LlmClient {

        private final RestClient restClient;

        public OllamaEdgeClient(@Value("${syncache.ollama.base-url}") String baseUrl) {
            this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        }

        @Override
        public String generate(LlmRequest request) {
            Map<String, Object> options = new HashMap<>();
            options.put("temperature", request.temperature());
            if (request.maxTokens() != null) {
                options.put("num_predict", request.maxTokens());
            }

            Map<String, Object> body = new HashMap<>();
            body.put("model", request.model());
            body.put("stream", false);
            body.put("options", options);
            body.put("messages", List.of(
                    Map.of("role", "system", "content", request.systemPrompt()),
                    Map.of("role", "user", "content", request.userPrompt())
            ));

            if (request.jsonMode()) {
                body.put("format", "json");
            }

            OllamaChatResponse response = restClient.post()
                    .uri("/api/chat")
                    .body(body)
                    .retrieve()
                    .body(OllamaChatResponse.class);

            if (response == null || response.message() == null || response.message().content() == null) {
                throw new RuntimeException("Empty response from Ollama Edge model: " + request.model());
            }
            return response.message().content().trim();
        }

        private record OllamaChatResponse(Message message) {
        }

        private record Message(String role, String content) {
        }
    }
