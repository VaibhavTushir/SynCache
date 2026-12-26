package org.vaibhav.syncache.service.readpath;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.vaibhav.syncache.config.SynCacheProperties;
import org.vaibhav.syncache.model.SearchHit;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SemanticEntropyRouterTest {

    @Test
    void evaluateSufficiency_returnsOneWithoutCallingLlmWhenFactsEmpty() {
        LlmClient llmClient = mock(LlmClient.class);
        SemanticEntropyRouter router = new SemanticEntropyRouter(llmClient, "qwen2.5:3b-instruct", new SynCacheProperties());

        int score = router.evaluateSufficiency("Who created Git?", List.of(), List.of());

        assertEquals(1, score);
        verifyNoInteractions(llmClient);
    }

    @Test
    void evaluateSufficiency_formatsFactsWithQuestionAndAnswerAndPreservesRawPrompt() {
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.generate(any())).thenReturn("8");

        SemanticEntropyRouter router = new SemanticEntropyRouter(llmClient, "qwen2.5:3b-instruct", new SynCacheProperties());
        List<SearchHit> facts = List.of(
                new SearchHit("cache:1", "Which port does HTTPS use?", "443", 0.90, 0.03),
                new SearchHit("cache:2", "   ", "Fallback answer without question.", 0.80, 0.02)
        );
        List<String> history = List.of("User: Hi | Assistant: Hello");

        int score = router.evaluateSufficiency("What port is HTTPS?", history, facts);

        assertEquals(8, score);

        ArgumentCaptor<LlmRequest> captor = ArgumentCaptor.forClass(LlmRequest.class);
        verify(llmClient).generate(captor.capture());
        LlmRequest req = captor.getValue();

        assertEquals(0.0, req.temperature());
        assertEquals(1, req.maxTokens());
        assertFalse(req.jsonMode());
        assertTrue(req.userPrompt().contains("Latest Question: What port is HTTPS?"));
        assertTrue(req.userPrompt().contains("User: Hi | Assistant: Hello"));
        assertTrue(req.userPrompt().contains("- Q: Which port does HTTPS use? | A: 443"));
        assertTrue(req.userPrompt().contains("- Fallback answer without question."));
    }

    @Test
    void evaluateSufficiency_parsesDigitsAndFallsBackToOne() {
        LlmClient llmClient = mock(LlmClient.class);
        SemanticEntropyRouter router = new SemanticEntropyRouter(llmClient, "qwen2.5:3b-instruct", new SynCacheProperties());
        List<SearchHit> facts = List.of(new SearchHit("cache:1", "Q?", "A.", 0.85, 0.02));

        when(llmClient.generate(any())).thenReturn(" 5 ");
        assertEquals(5, router.evaluateSufficiency("Q?", List.of(), facts));

        when(llmClient.generate(any())).thenReturn("Score");
        assertEquals(1, router.evaluateSufficiency("Q?", List.of(), facts));

        when(llmClient.generate(any())).thenReturn(null);
        assertEquals(1, router.evaluateSufficiency("Q?", List.of(), facts));
    }
}
