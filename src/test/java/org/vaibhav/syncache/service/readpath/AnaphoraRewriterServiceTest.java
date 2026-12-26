package org.vaibhav.syncache.service.readpath;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.vaibhav.syncache.service.llm.LlmClient;
import org.vaibhav.syncache.service.llm.LlmRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AnaphoraRewriterServiceTest {

    private static final List<String> HISTORY = List.of(
            "User: Who created Git? | Assistant: Linus Torvalds created Git in 2005."
    );

    @ParameterizedTest
    @ValueSource(strings = {
            "Who developed the Python programming language and in what year was it first released?",
            "Who invented the World Wide Web and in what year did he propose it?",
            "What is the capital city of Japan and what is its official currency?",
            "Who wrote the novel 1984 and in what year was it published?",
            "Who formulated the three laws of motion and in which book were they published?"
    })
    void resolveForRetrieval_skipsLlmForSelfContainedCompoundQueries(String prompt) {
        LlmClient llmClient = mock(LlmClient.class);
        AnaphoraRewriterService rewriter = new AnaphoraRewriterService(llmClient, "qwen2.5:3b-instruct");

        String result = rewriter.resolveForRetrieval(prompt, HISTORY);

        assertEquals(prompt, result);
        verifyNoInteractions(llmClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "What year did he first release it?",
            "Where was he working when he proposed it?",
            "Which operating system kernel did he create before it?",
            "What is Python and how does it compare to that?"
    })
    void resolveForRetrieval_invokesLlmForCrossTurnPronounsAndDemonstratives(String prompt) {
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.generate(any(LlmRequest.class))).thenReturn("Rewritten standalone query");
        AnaphoraRewriterService rewriter = new AnaphoraRewriterService(llmClient, "qwen2.5:3b-instruct");

        String result = rewriter.resolveForRetrieval(prompt, HISTORY);

        assertEquals("Rewritten standalone query", result);
        verify(llmClient).generate(any(LlmRequest.class));
    }

    @Test
    void resolveForRetrieval_skipsLlmWhenHistoryIsEmpty() {
        LlmClient llmClient = mock(LlmClient.class);
        AnaphoraRewriterService rewriter = new AnaphoraRewriterService(llmClient, "qwen2.5:3b-instruct");

        String result = rewriter.resolveForRetrieval("What year did he first release it?", List.of());

        assertEquals("What year did he first release it?", result);
        verifyNoInteractions(llmClient);
    }

    @Test
    void resolveForRetrieval_stripsMarkdownAndOutputPrefix() {
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.generate(any(LlmRequest.class)))
                .thenReturn("Output: \"What year did **Linus Torvalds** first release `Git`?\"");
        AnaphoraRewriterService rewriter = new AnaphoraRewriterService(llmClient, "qwen2.5:3b-instruct");

        String result = rewriter.resolveForRetrieval("What year did he first release it?", HISTORY);

        assertEquals("What year did Linus Torvalds first release Git?", result);
    }
}
