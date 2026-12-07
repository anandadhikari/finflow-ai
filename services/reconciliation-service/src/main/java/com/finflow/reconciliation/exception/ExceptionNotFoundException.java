package com.finflow.reconciliation.exception;

import java.util.UUID;

/** Maps to HTTP 404. */
public class ExceptionNotFoundException extends RuntimeException {

    public ExceptionNotFoundException(UUID id) {
        super("Reconciliation exception %s was not found".formatted(id));
    }
}
