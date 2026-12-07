package com.finflow.payment.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.finflow.payment.entity.PaymentAttemptStatus;

import java.time.Instant;

/**
 * One completed gateway attempt.
 *
 * @param requestPayload  what the service sent to the gateway
 * @param responsePayload what the gateway answered
 */
public record PaymentAttemptResponse(
        int attemptNumber,
        PaymentAttemptStatus status,
        Instant attemptedAt,
        JsonNode requestPayload,
        JsonNode responsePayload
) {
}
