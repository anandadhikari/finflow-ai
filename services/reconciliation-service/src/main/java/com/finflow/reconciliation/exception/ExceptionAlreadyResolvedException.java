package com.finflow.reconciliation.exception;

import com.finflow.reconciliation.entity.ExceptionStatus;

import java.util.UUID;

/** Maps to HTTP 409: the resolution is audited, so it can only happen once. */
public class ExceptionAlreadyResolvedException extends RuntimeException {

    public ExceptionAlreadyResolvedException(UUID id, ExceptionStatus status) {
        super("Reconciliation exception %s is %s and cannot be resolved again".formatted(id, status));
    }
}
