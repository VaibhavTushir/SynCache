package org.vaibhav.syncache.service.llm;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

@Service
@Primary
public class RoutingLlmClient implements LlmClient {

    private final OllamaEdgeClient edgeClient;
    private final GeminiOracleClient oracleClient;

    public RoutingLlmClient(OllamaEdgeClient edgeClient, GeminiOracleClient oracleClient) {
        this.edgeClient = edgeClient;
        this.oracleClient = oracleClient;
    }

    @Override
    public String generate(LlmRequest request) {
        if (request.model() == null || request.model().isBlank()) {
            throw new IllegalArgumentException("Model name must not be blank");
        }
        String model = request.model().trim().toLowerCase();

        if (model.startsWith("gemini")) {
            return oracleClient.generate(request);
        }
        return edgeClient.generate(request);
    }
}