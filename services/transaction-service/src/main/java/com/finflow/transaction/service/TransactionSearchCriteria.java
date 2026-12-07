package com.finflow.transaction.service;

import com.finflow.transaction.entity.TransactionStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Optional filters for {@code GET /api/v1/transactions}. A null field means "do not filter".
 */
public record TransactionSearchCriteria(
        TransactionStatus status,
        UUID customerId,
        Instant createdFrom,
        Instant createdTo
) {
}
