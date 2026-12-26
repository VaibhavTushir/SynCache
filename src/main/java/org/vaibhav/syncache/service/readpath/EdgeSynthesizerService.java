package org.vaibhav.syncache.service.readpath;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.vaibhav.syncache.model.SearchHit;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class EdgeSynthesizerService {

    private final LlmClient edgeLlmClient;
    private final String synthesizerModel;

    public EdgeSynthesizerService(
            LlmClient edgeLlmClient,
            @Value("${syncache.models.synthesizer}") String synthesizerModel
    ) {
        this.edgeLlmClient = edgeLlmClient;
        this.synthesizerModel = synthesizerModel;
    }

    public String synthesize(String rawPrompt, List<String> history, List<SearchHit> retrievedFacts) {
        String historyBlock = (history == null || history.isEmpty())
                ? "None"
                : String.join("\n", history);

        String factsBlock = retrievedFacts.stream()
                .map(hit -> (hit.standaloneQuery() != null && !hit.standaloneQuery().isBlank())
                        ? "- Q: " + hit.standaloneQuery().trim() + " | A: " + hit.cachedResponse()
                        : "- " + hit.cachedResponse())
                .collect(Collectors.joining("\n"));

        String systemPrompt = """
                You are a concise, strictly grounded answer synthesizer.
                Answer the User's Latest Question using ONLY the provided Verified Facts, respecting the context and tone of the Conversation History.
                Combine multiple facts smoothly if needed. Do not invent external facts.
                """;

        String userPrompt = "Conversation History:\n" + historyBlock
                + "\n\nVerified Facts:\n" + factsBlock
                + "\n\nLatest Question: " + rawPrompt;

        return edgeLlmClient.generate(LlmRequest.of(synthesizerModel, systemPrompt, userPrompt, 0.4));
    }
}