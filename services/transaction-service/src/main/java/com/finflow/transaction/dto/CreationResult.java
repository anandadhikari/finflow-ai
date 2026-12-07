package com.finflow.transaction.dto;

/**
 * Outcome of a create call. {@code created} is false when the request was an idempotent replay,
 * which lets the controller answer 200 instead of 201 without creating a second transaction.
 */
public record CreationResult(TransactionResponse transaction, boolean created) {
}
