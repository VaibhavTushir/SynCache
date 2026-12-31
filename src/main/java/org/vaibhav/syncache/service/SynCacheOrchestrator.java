package org.vaibhav.syncache.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.vaibhav.syncache.config.SynCacheProperties;
import org.vaibhav.syncache.model.ChatTurn;
import org.vaibhav.syncache.model.GatewayResponse;
import org.vaibhav.syncache.model.QueryRequest;
import org.vaibhav.syncache.model.SearchHit;
import org.vaibhav.syncache.service.embedding.EmbeddingClient;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;
import org.vaibhav.syncache.service.readpath.*;
import org.vaibhav.syncache.service.writepath.AsyncLibrarianWorker;

import java.util.*;

@Service
public class SynCacheOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(SynCacheOrchestrator.class);

    private final SessionHistoryService sessionHistoryService;
    private final AnaphoraRewriterService anaphoraRewriterService;
    private final EmbeddingClient embeddingClient;
    private final HybridSearchService hybridSearchService;
    private final SemanticEntropyRouter semanticEntropyRouter;
    private final EdgeSynthesizerService edgeSynthesizerService;
    private final LlmClient llmClient;
    private final AsyncLibrarianWorker librarianWorker;
    private final TelemetryLogger telemetryLogger;
    private final SynCacheProperties properties;
    private final String oracleModel;

    public SynCacheOrchestrator(
            SessionHistoryService sessionHistoryService,
            AnaphoraRewriterService anaphoraRewriterService,
            EmbeddingClient embeddingClient,
            HybridSearchService hybridSearchService,
            SemanticEntropyRouter semanticEntropyRouter,
            EdgeSynthesizerService edgeSynthesizerService,
            LlmClient llmClient,
            AsyncLibrarianWorker librarianWorker,
            TelemetryLogger telemetryLogger,
            SynCacheProperties properties,
            @Value("${syncache.models.oracle}") String oracleModel
    ) {
        this.sessionHistoryService = sessionHistoryService;
        this.anaphoraRewriterService = anaphoraRewriterService;
        this.embeddingClient = embeddingClient;
        this.hybridSearchService = hybridSearchService;
        this.semanticEntropyRouter = semanticEntropyRouter;
        this.edgeSynthesizerService = edgeSynthesizerService;
        this.llmClient = llmClient;
        this.librarianWorker = librarianWorker;
        this.telemetryLogger = telemetryLogger;
        this.properties = properties;
        this.oracleModel = oracleModel;
    }

    public GatewayResponse handleQuery(QueryRequest request) {
        long pipelineStartNs = System.nanoTime();
        String sessionId = (request.sessionId() == null || request.sessionId().isBlank())
                ? "default-" + UUID.randomUUID()
                : request.sessionId().trim();
        String rawPrompt = request.prompt() == null ? "" : request.prompt().trim();

        Map<String, Long> stepMs = new LinkedHashMap<>();
        stepMs.put("history", 0L);
        stepMs.put("rewrite", 0L);
        stepMs.put("embed", 0L);
        stepMs.put("search", 0L);
        stepMs.put("route", 0L);
        stepMs.put("synth", 0L);
        stepMs.put("oracle", 0L);

        log.info("==================== [QUERY START] session={} ====================", sessionId);
        log.info("[STEP 0][INPUT] rawPrompt=\"{}\"", rawPrompt);

        // Step 1: Fetch non-destructive sliding window history from Redis
        long t0 = System.nanoTime();
        List<String> recentHistory = sessionHistoryService.getRecentContext(sessionId);
        long historyMs = elapsedMs(t0);
        stepMs.put("history", historyMs);
        log.info("[STEP 1][HISTORY] loaded {} turn(s) in {} ms", recentHistory.size(), historyMs);

        // Step 2: Anaphora resolution for clean retrieval query
        long t1 = System.nanoTime();
        String standaloneQuery = anaphoraRewriterService.resolveForRetrieval(rawPrompt, recentHistory);
        long rewriteMs = elapsedMs(t1);
        stepMs.put("rewrite", rewriteMs);
        log.info("[STEP 2][REWRITE] standaloneQuery=\"{}\" ({} ms)", standaloneQuery, rewriteMs);

        // Step 3: Dense embedding of standalone retrieval query
        long t2 = System.nanoTime();
        float[] queryVector = embeddingClient.embed(standaloneQuery);
        long embedMs = elapsedMs(t2);
        stepMs.put("embed", embedMs);
        log.info("[STEP 3][EMBED] generated {}-dim vector ({} ms)", queryVector.length, embedMs);

        // Step 4: Hybrid HNSW + BM25 search fused with RRF
        int topK = properties.getSearch().getTopK();
        long t3 = System.nanoTime();
        List<SearchHit> hits = hybridSearchService.search(standaloneQuery, queryVector, topK);
        long searchMs = elapsedMs(t3);
        stepMs.put("search", searchMs);

        SearchHit bestCosineHit = hits.stream()
                .max(Comparator.comparingDouble(SearchHit::cosineSimilarity))
                .orElse(null);
        double maxCosineSim = bestCosineHit != null ? bestCosineHit.cosineSimilarity() : 0.0;

        log.info("[STEP 4][HYBRID_SEARCH] returned {} hit(s), maxCosineSim={} ({} ms)",
                hits.size(), String.format(Locale.US, "%.4f", maxCosineSim), searchMs);
        for (int i = 0; i < hits.size(); i++) {
            SearchHit h = hits.get(i);
            log.info("   hit[{}] id={} cos={} rrf={} fact=\"{}\"",
                    i, h.id(), String.format(Locale.US, "%.4f", h.cosineSimilarity()),
                    String.format(Locale.US, "%.4f", h.rrfScore()), h.cachedResponse());
        }

        // Step 5 & 6: 3-Tier Routing Gate based on calibrated maxCosineSim
        String routeTaken;
        int routerScore = -1;
        String finalAnswer;
        boolean invokedOracle = false;

        double directHitThreshold = properties.getRouting().getDirectHitThreshold();
        double nearMissThreshold = properties.getRouting().getNearMissThreshold();
        int sufficiencyPassScore = properties.getRouting().getSufficiencyPassScore();

        if (maxCosineSim > directHitThreshold && bestCosineHit != null) {
            routeTaken = "EXACT_HIT";
            finalAnswer = bestCosineHit.cachedResponse();
            librarianWorker.incrementLfuAsync(List.of(bestCosineHit.id()));
            log.info("[STEP 5][ROUTE] maxCosineSim ({}) > {} -> DIRECT SERVE from key {}",
                    String.format(Locale.US, "%.4f", maxCosineSim), directHitThreshold, bestCosineHit.id());

        } else if (maxCosineSim >= nearMissThreshold && !hits.isEmpty()) {
            long t4 = System.nanoTime();
            routerScore = semanticEntropyRouter.evaluateSufficiency(rawPrompt, recentHistory, hits);
            long routeMs = elapsedMs(t4);
            stepMs.put("route", routeMs);
            log.info("[STEP 5][ENTROPY_ROUTER] 1-token sufficiency score = {}/9 ({} ms)", routerScore, routeMs);

            if (routerScore >= sufficiencyPassScore) {
                routeTaken = "EDGE_SYNTH";
                librarianWorker.incrementLfuAsync(hits.stream().map(SearchHit::id).toList());
                long t5 = System.nanoTime();
                finalAnswer = edgeSynthesizerService.synthesize(rawPrompt, recentHistory, hits);
                long synthMs = elapsedMs(t5);
                stepMs.put("synth", synthMs);
                log.info("[STEP 6][EDGE_SYNTH] synthesized answer locally ({} ms): \"{}\"", synthMs, finalAnswer);
            } else {
                routeTaken = "ORACLE_FAILOVER";
                invokedOracle = true;
                long t6 = System.nanoTime();
                finalAnswer = callOracle(rawPrompt, recentHistory);
                long oracleMs = elapsedMs(t6);
                stepMs.put("oracle", oracleMs);
                log.info("[STEP 6][ORACLE_FAILOVER] routerScore {} < {} -> called {} ({} ms)",
                        routerScore, sufficiencyPassScore, oracleModel, oracleMs);
            }

        } else {
            routeTaken = "ORACLE_MISS";
            invokedOracle = true;
            long t6 = System.nanoTime();
            finalAnswer = callOracle(rawPrompt, recentHistory);
            long oracleMs = elapsedMs(t6);
            stepMs.put("oracle", oracleMs);
            log.info("[STEP 5-6][ORACLE_MISS] maxCosineSim ({}) < {} -> called {} ({} ms)",
                    String.format(Locale.US, "%.4f", maxCosineSim), nearMissThreshold, oracleModel, oracleMs);
        }

        // Step 7: Persist turn to Redis history + async Librarian enqueue if Oracle answered
        sessionHistoryService.appendTurn(
                sessionId,
                new ChatTurn(rawPrompt, standaloneQuery, finalAnswer, routeTaken, System.currentTimeMillis())
        );

        if (invokedOracle) {
            librarianWorker.enqueue(standaloneQuery, finalAnswer);
        }

        long totalMs = elapsedMs(pipelineStartNs);
        log.info("[STEP 7][COMPLETE] route={} total={} ms | timings={}", routeTaken, totalMs, stepMs);
        log.info("==================== [QUERY END]   session={} ====================", sessionId);

        telemetryLogger.record(
                sessionId,
                rawPrompt,
                standaloneQuery,
                routeTaken,
                maxCosineSim,
                routerScore,
                stepMs,
                totalMs
        );

        return new GatewayResponse(
                finalAnswer,
                routeTaken,
                routerScore,
                stepMs.get("embed"),
                stepMs.get("search"),
                stepMs.get("route"),
                stepMs.get("synth"),
                totalMs
        );
    }

    private String callOracle(String rawPrompt, List<String> recentHistory) {
        String historyBlock = (recentHistory == null || recentHistory.isEmpty())
                ? "None"
                : String.join("\n", recentHistory);

        String systemPrompt = """
                You are a helpful, accurate assistant.
                Use the Conversation History to understand context and pronouns, and answer the user's Latest Question clearly and concisely.
                """;

        String userPrompt = "Conversation History:\n" + historyBlock
                + "\n\nLatest Question: " + rawPrompt;

        return llmClient.generate(LlmRequest.of(oracleModel, systemPrompt, userPrompt, 0.3));
    }

    private long elapsedMs(long startNs) {
        return (System.nanoTime() - startNs) / 1_000_000;
    }
}