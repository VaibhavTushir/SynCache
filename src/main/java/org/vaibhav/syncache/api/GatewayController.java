package org.vaibhav.syncache.api;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.vaibhav.syncache.llm.OllamaClient;
import org.vaibhav.syncache.model.LlmResult;

@RestController
@RequestMapping("/api/v1/gateway")
public class GatewayController {
    private final OllamaClient ollamaClient;

    public GatewayController(OllamaClient ollamaClient) {
        this.ollamaClient = ollamaClient;
    }

    @PostMapping("/query")
    public LlmResult processQuery(@RequestBody GatewayRequest request) {
        return ollamaClient.generateFactualResponse(request.prompt());
    }
}
