package com.finflow.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * Payload of a transaction status event ({@link EventTypes#TRANSACTION_CANCELLED} and
 * {@link EventTypes#TRANSACTION_STATUS_CHANGED}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TransactionStatusChangedPayload(
        UUID transactionId,
        String transactionRef,
        String status
) {
}
