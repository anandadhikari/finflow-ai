package com.finflow.ai.exception;

import java.util.UUID;

/** Maps to HTTP 404. */
public class InvestigationNotFoundException extends RuntimeException {

    public InvestigationNotFoundException(UUID id) {
        super("Investigation %s was not found".formatted(id));
    }
}
