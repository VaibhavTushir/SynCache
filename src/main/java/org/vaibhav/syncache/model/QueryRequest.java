package org.vaibhav.syncache.model;

public record QueryRequest(
        String sessionId,
        String prompt
) {
}