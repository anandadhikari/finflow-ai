package com.finflow.reconciliation.exception;

import java.util.UUID;

/** Maps to HTTP 404. */
public class SettlementBatchNotFoundException extends RuntimeException {

    public SettlementBatchNotFoundException(UUID id) {
        super("Settlement batch %s was not found".formatted(id));
    }
}
