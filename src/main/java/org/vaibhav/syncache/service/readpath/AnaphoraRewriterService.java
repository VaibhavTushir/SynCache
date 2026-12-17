package org.vaibhav.syncache.service.readpath;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class AnaphoraRewriterService {

    private static final Pattern ANAPHORA_PATTERN = Pattern.compile(
            "\\b(he|him|his|she|her|hers|it|its|they|them|their|theirs|this|that|these|those|former|latter|above|same)\\b",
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
        // 0ms Java gatekeeper: skip Edge GPU if prompt is blank, no history exists, or no pronouns are detected
        if (rawPrompt == null || rawPrompt.isBlank()
                || recentHistory == null || recentHistory.isEmpty()
                || !ANAPHORA_PATTERN.matcher(rawPrompt).find()) {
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

    private static String stripMarkdown(String text) {
        if (text == null) {
            return "";
        }
        return MARKDOWN_PATTERN.matcher(text).replaceAll("").trim();
    }
}