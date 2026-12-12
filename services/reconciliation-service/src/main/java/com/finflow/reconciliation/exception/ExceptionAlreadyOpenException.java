package com.finflow.reconciliation.exception;

import java.util.UUID;

/** Maps to HTTP 409: only a RESOLVED or IGNORED exception has a terminal state to reopen. */
public class ExceptionAlreadyOpenException extends RuntimeException {

    public ExceptionAlreadyOpenException(UUID id) {
        super("Reconciliation exception %s is already OPEN".formatted(id));
    }
}
