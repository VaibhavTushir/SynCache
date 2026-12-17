package org.vaibhav.syncache.model;

public record OllamaRequest(
        String model,
        String prompt,
        Boolean stream
) {
}
