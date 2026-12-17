package org.vaibhav.syncache.service.llm;

public record LlmRequest(
        String model,
        String systemPrompt,
        String userPrompt,
        double temperature,
        Integer maxTokens,   // null = unlimited; 1 = prefill-locked 1-token router
        boolean jsonMode     // true = forces strict JSON output (for Librarian)
) {
    // Convenience factory for standard text generation
    public static LlmRequest of(String model, String systemPrompt, String userPrompt, double temperature) {
        return new LlmRequest(model, systemPrompt, userPrompt, temperature, null, false);
    }
}