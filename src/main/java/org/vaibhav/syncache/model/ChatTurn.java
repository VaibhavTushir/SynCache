package org.vaibhav.syncache.model;

public record ChatTurn(
        String rawPrompt,
        String standaloneQuery,
        String answer,
        String routeTaken,
        long timestamp
) {
    public String toPromptLine() {
        return "User: " + rawPrompt + " | Assistant: " + answer;
    }
}