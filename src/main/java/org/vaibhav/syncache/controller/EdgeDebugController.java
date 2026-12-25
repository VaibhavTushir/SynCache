package org.vaibhav.syncache.controller;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;

@RestController
@RequestMapping("/api/v1/debug/edge")
public class EdgeDebugController {

    private final LlmClient edgeLlmClient;
    private final String defaultModel;

    public EdgeDebugController(
            @Qualifier("edgeLlmClient") LlmClient edgeLlmClient,
            @Value("${syncache.models.synthesizer}") String defaultModel
    ) {
        this.edgeLlmClient = edgeLlmClient;
        this.defaultModel = defaultModel;
    }

    @PostMapping("/query")
    public ResponseEntity<EdgeDebugResponse> query(@RequestBody EdgeDebugRequest request) {
        if (request == null || request.prompt() == null || request.prompt().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        String targetModel = (request.model() == null || request.model().isBlank())
                ? defaultModel
                : request.model().trim();

        long startNs = System.nanoTime();
        String output = edgeLlmClient.generate(LlmRequest.of(
                targetModel,
                "You are a concise, accurate assistant.",
                request.prompt().trim(),
                0.2
        ));
        long latencyMs = (System.nanoTime() - startNs) / 1_000_000;

        return ResponseEntity.ok(new EdgeDebugResponse(targetModel, output, latencyMs));
    }

    public record EdgeDebugRequest(String prompt, String model) {}

    public record EdgeDebugResponse(String model, String output, long latencyMs) {}
}
