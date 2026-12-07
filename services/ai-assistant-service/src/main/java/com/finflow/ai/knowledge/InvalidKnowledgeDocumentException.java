package com.finflow.ai.knowledge;

import java.util.List;

/** Raised when an uploaded document cannot be used. Maps to HTTP 400. */
public class InvalidKnowledgeDocumentException extends RuntimeException {

    private final List<String> problems;

    public InvalidKnowledgeDocumentException(List<String> problems) {
        super("Knowledge document is invalid");
        this.problems = List.copyOf(problems);
    }

    public List<String> getProblems() {
        return problems;
    }
}
