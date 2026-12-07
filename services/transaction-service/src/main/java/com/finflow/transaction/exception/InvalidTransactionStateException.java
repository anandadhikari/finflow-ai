package com.finflow.transaction.exception;

import com.finflow.transaction.entity.TransactionStatus;

import java.util.UUID;

/**
 * Raised when a status transition is not allowed for the transaction's current state.
 * Maps to HTTP 409 Conflict.
 */
public class InvalidTransactionStateException extends RuntimeException {

    public InvalidTransactionStateException(UUID id, TransactionStatus current, TransactionStatus requested) {
        super("Transaction %s is %s and cannot move to %s".formatted(id, current, requested));
    }
}
