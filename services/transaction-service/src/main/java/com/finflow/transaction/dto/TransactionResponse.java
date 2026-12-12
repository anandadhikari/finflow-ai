package com.finflow.transaction.dto;

import com.finflow.transaction.entity.TransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Transaction representation returned by the API. Entities are never exposed directly.
 */
public record TransactionResponse(
        UUID id,
        String transactionRef,
        UUID customerId,
        BigDecimal amount,
        String currency,
        TransactionStatus status,
        String paymentMethod,
        Instant createdAt,
        Instant updatedAt,
        Instant refundedAt
) {
}
