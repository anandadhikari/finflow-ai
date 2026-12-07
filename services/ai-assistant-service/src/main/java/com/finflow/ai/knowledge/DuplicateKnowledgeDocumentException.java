package com.finflow.ai.knowledge;

/** Raised when a document with the same name is already in the knowledge base. Maps to HTTP 409. */
public class DuplicateKnowledgeDocumentException extends RuntimeException {

    public DuplicateKnowledgeDocumentException(String documentName) {
        super("Knowledge document '%s' already exists".formatted(documentName));
    }
}
