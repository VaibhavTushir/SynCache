package org.vaibhav.syncache.service.llm;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.vaibhav.syncache.service.llm.GeminiOracleClient.Candidate;
import org.vaibhav.syncache.service.llm.GeminiOracleClient.Content;
import org.vaibhav.syncache.service.llm.GeminiOracleClient.GeminiResponse;
import org.vaibhav.syncache.service.llm.GeminiOracleClient.Part;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GeminiOracleClientTest {

    private final GeminiOracleClient client = new GeminiOracleClient("test-key");

    @Test
    void extractAnswerText_joinsMultipleTextParts() {
        GeminiResponse response = new GeminiResponse(List.of(
                new Candidate(
                        new Content(List.of(
                                new Part("The capital ", false),
                                new Part("city of Japan is ", false),
                                new Part("Tokyo.", null)
                        )),
                        "STOP"
                )
        ));

        assertEquals("The capital city of Japan is Tokyo.", client.extractAnswerText(response, "gemini-test"));
    }

    @Test
    void extractAnswerText_skipsThoughtParts() {
        GeminiResponse response = new GeminiResponse(List.of(
                new Candidate(
                        new Content(List.of(
                                new Part("Internal reasoning...", true),
                                new Part("Paris is ", false),
                                new Part("the capital of France.", null)
                        )),
                        "STOP"
                )
        ));

        assertEquals("Paris is the capital of France.", client.extractAnswerText(response, "gemini-test"));
    }

    @Test
    void extractAnswerText_returnsTextEvenWithNonStopFinishReason() {
        GeminiResponse response = new GeminiResponse(List.of(
                new Candidate(
                        new Content(List.of(new Part("Partial answer text", false))),
                        "MAX_TOKENS"
                )
        ));

        assertEquals("Partial answer text", client.extractAnswerText(response, "gemini-test"));
    }

    @Test
    void extractAnswerText_throwsWhenEmptyOrOnlyThoughts() {
        assertThrows(RuntimeException.class, () -> client.extractAnswerText(null, "gemini-test"));
        assertThrows(RuntimeException.class, () -> client.extractAnswerText(new GeminiResponse(List.of()), "gemini-test"));

        GeminiResponse thoughtsOnly = new GeminiResponse(List.of(
                new Candidate(
                        new Content(List.of(new Part("Only thinking", true))),
                        "STOP"
                )
        ));
        assertThrows(RuntimeException.class, () -> client.extractAnswerText(thoughtsOnly, "gemini-test"));
    }

    @Test
    void executeWithRetry_retriesTransient429And5xxAndSucceeds() {
        AtomicInteger attempts = new AtomicInteger(0);

        String result = client.executeWithRetry(() -> {
            int attempt = attempts.incrementAndGet();
            if (attempt == 1) {
                throw HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests", null, null, null);
            }
            if (attempt == 2) {
                throw HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", null, null, null);
            }
            if (attempt == 3) {
                throw HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", null, null, null);
            }
            return "ok";
        }, 0L);

        assertEquals("ok", result);
        assertEquals(4, attempts.get());
    }

    @Test
    void executeWithRetry_doesNotRetryNonRetryable400() {
        AtomicInteger attempts = new AtomicInteger(0);

        assertThrows(HttpClientErrorException.BadRequest.class, () ->
                client.executeWithRetry(() -> {
                    attempts.incrementAndGet();
                    throw HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", null, null, null);
                }, 0L));

        assertEquals(1, attempts.get());
    }
}
