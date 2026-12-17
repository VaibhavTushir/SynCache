package org.vaibhav.syncache.service.llm;

public interface LlmClient {
    String generate(LlmRequest request);
}
