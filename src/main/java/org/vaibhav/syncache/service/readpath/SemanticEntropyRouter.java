package org.vaibhav.syncache.service.readpath;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.vaibhav.syncache.config.SynCacheProperties;
import org.vaibhav.syncache.model.SearchHit;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class SemanticEntropyRouter {

    private static final Logger log = LoggerFactory.getLogger(SemanticEntropyRouter.class);

    private final LlmClient edgeLlmClient;
    private final String evaluatorModel;
    private final SynCacheProperties properties;

    public SemanticEntropyRouter(
            LlmClient edgeLlmClient,
            @Value("${syncache.models.evaluator}") String evaluatorModel,
            SynCacheProperties properties
    ) {
        this.edgeLlmClient = edgeLlmClient;
        this.evaluatorModel = evaluatorModel;
        this.properties = properties;
    }

    public int evaluateSufficiency(String rawPrompt, List<String> history, List<SearchHit> retrievedFacts) {
        if (retrievedFacts == null || retrievedFacts.isEmpty()) {
            return 1;
        }

        String historyBlock = (history == null || history.isEmpty())
                ? "None"
                : String.join("\n", history);

        String factsBlock = retrievedFacts.stream()
                .map(SemanticEntropyRouter::formatFact)
                .collect(Collectors.joining("\n"));

        String systemPrompt = """
                You are a strict factual sufficiency router.
                Compare the Latest Question (using Conversation History for context) against the Cached Facts.
                Rate from 1 to 9 if the Cached Facts contain EVERY detail needed to answer accurately:
                8-9 = Complete: every entity, number, and sub-question is explicitly answered.
                4-7 = Partial: topic matches, but at least one detail, hop, or exact entity/version is missing or different.
                1-3 = Irrelevant or conflicting.
                Output ONLY a single digit (1-9). No words, no punctuation.
                """;

        String userPrompt = "Conversation History:\n" + historyBlock
                + "\n\nLatest Question: " + rawPrompt
                + "\n\nCached Facts:\n" + factsBlock
                + "\n\nScore (1-9):";

        LlmRequest request = new LlmRequest(
                evaluatorModel,
                systemPrompt,
                userPrompt,
                0.0, // Deterministic greedy decode
                properties.getRouting().getMaxTokens(),   // Hardware constraint: num_predict = 1 (prefill-locked)
                false
        );

        String rawToken = edgeLlmClient.generate(request);
        int score = parseSingleDigit(rawToken);
        log.info("[ROUTER] rawToken=\"{}\" -> score={}", rawToken, score);
        return score;
    }

    static String formatFact(SearchHit hit) {
        if (hit.standaloneQuery() != null && !hit.standaloneQuery().isBlank()) {
            return "- Q: " + hit.standaloneQuery().trim() + " | A: " + hit.cachedResponse();
        }
        return "- " + hit.cachedResponse();
    }

    private int parseSingleDigit(String token) {
        if (token != null) {
            for (char c : token.toCharArray()) {
                if (c >= '1' && c <= '9') {
                    return c - '0';
                }
            }
        }
        return 1; // Zero-Hallucination Bound failover
    }
}