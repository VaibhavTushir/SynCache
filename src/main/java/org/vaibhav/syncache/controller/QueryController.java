package org.vaibhav.syncache.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.vaibhav.syncache.model.ChatTurn;
import org.vaibhav.syncache.model.GatewayResponse;
import org.vaibhav.syncache.model.QueryRequest;
import org.vaibhav.syncache.service.SynCacheOrchestrator;
import org.vaibhav.syncache.service.readpath.SessionHistoryService;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class    QueryController {

    private final SynCacheOrchestrator orchestrator;
    private final SessionHistoryService sessionHistoryService;

    public QueryController(SynCacheOrchestrator orchestrator, SessionHistoryService sessionHistoryService) {
        this.orchestrator = orchestrator;
        this.sessionHistoryService = sessionHistoryService;
    }

    @PostMapping("/query")
    public ResponseEntity<GatewayResponse> query(@RequestBody QueryRequest request) {
        if (request == null || request.prompt() == null || request.prompt().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(orchestrator.handleQuery(request));
    }

    @GetMapping("/history/{sessionId}")
    public ResponseEntity<List<ChatTurn>> history(@PathVariable String sessionId) {
        return ResponseEntity.ok(sessionHistoryService.getFullHistory(sessionId));
    }
}