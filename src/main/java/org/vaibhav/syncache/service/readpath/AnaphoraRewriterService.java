package org.vaibhav.syncache.service.readpath;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class AnaphoraRewriterService {

    private static final Pattern DEMONSTRATIVE_PATTERN = Pattern.compile(
            "\\b(this|that|these|those|former|latter|above|same)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern THIRD_PERSON_PRONOUN_PATTERN = Pattern.compile(
            "\\b(he|him|his|she|her|hers|it|its|they|them|their|theirs)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern COORDINATING_CLAUSE_PATTERN = Pattern.compile(
            "\\b(?:and|but)\\s+(?:in\\s+what|in\\s+which|what|when|where|which|who|how|did|does|do|was|were|is|are|can|could|has|have)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern MARKDOWN_PATTERN = Pattern.compile("[*`]+");

    private final LlmClient edgeLlmClient;
    private final String rewriterModel;

    public AnaphoraRewriterService(
            LlmClient edgeLlmClient,
            @Value("${syncache.models.rewriter}") String rewriterModel
    ) {
        this.edgeLlmClient = edgeLlmClient;
        this.rewriterModel = rewriterModel;
    }

    public String resolveForRetrieval(String rawPrompt, List<String> recentHistory) {
        // 0ms Java gatekeeper: skip Edge GPU if prompt is blank, no history exists, or no cross-turn reference is detected
        if (rawPrompt == null || rawPrompt.isBlank()
                || recentHistory == null || recentHistory.isEmpty()
                || !needsAnaphoraResolution(rawPrompt)) {
            return rawPrompt;
        }

        String contextBlock = recentHistory.stream()
                .map(AnaphoraRewriterService::stripMarkdown)
                .collect(Collectors.joining("\n"));

        String systemPrompt = """
                You are a query de-anaphorization engine for database search.
                Rewrite the user's latest question into a standalone, context-independent search query using the conversation history.
                Rules:
                1. Replace EVERY pronoun (he, him, his, she, her, it, its, they, them, this, that, these, those) with the exact entity it refers to.
                2. Output plain text ONLY—no Markdown, no asterisks, no quotes, and no explanation.
                3. Do not answer the question.
                4. ONLY substitute entities explicitly present in the History. Never invent or guess entities from outside the History; if a pronoun refers to something inside the Latest Question itself or not present in the History, return the Latest Question unchanged.

                Example:
                History:
                User: Who invented the telephone?
                Assistant: Alexander Graham Bell invented the telephone in 1876.
                Latest Question: Where was he born and when did he patent it?
                Output: Where was Alexander Graham Bell born and when did Alexander Graham Bell patent the telephone?
                """;

        String userPrompt = "History:\n" + contextBlock + "\n\nLatest Question: " + rawPrompt;

        LlmRequest request = new LlmRequest(
                rewriterModel,
                systemPrompt,
                userPrompt,
                0.1,
                64,
                false
        );

        String rewritten = edgeLlmClient.generate(request);
        if (rewritten == null || rewritten.isBlank()) {
            return rawPrompt;
        }

        return stripMarkdown(rewritten)
                .replaceFirst("(?i)^output:\\s*", "")
                .replaceAll("^\"|\"$", "")
                .trim();
    }

    boolean needsAnaphoraResolution(String rawPrompt) {
        if (rawPrompt == null || rawPrompt.isBlank()) {
            return false;
        }
        if (DEMONSTRATIVE_PATTERN.matcher(rawPrompt).find()) {
            return true;
        }
        Matcher clauseMatcher = COORDINATING_CLAUSE_PATTERN.matcher(rawPrompt);
        String leadingClause = clauseMatcher.find()
                ? rawPrompt.substring(0, clauseMatcher.start())
                : rawPrompt;
        return THIRD_PERSON_PRONOUN_PATTERN.matcher(leadingClause).find();
    }

    private static String stripMarkdown(String text) {
        if (text == null) {
            return "";
        }
        return MARKDOWN_PATTERN.matcher(text).replaceAll("").trim();
    }
}