package com.finflow.payment.dto;

import com.finflow.payment.entity.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Payment representation returned by the API. Entities are never exposed directly. */
public record PaymentResponse(
        UUID id,
        UUID transactionId,
        String transactionRef,
        UUID customerId,
        BigDecimal amount,
        String currency,
        String gatewayReference,
        PaymentStatus status,
        String failureCode,
        String failureReason,
        int attemptNumber,
        Instant createdAt,
        Instant updatedAt,
        Instant refundedAt,
        String refundReference
) {
}
