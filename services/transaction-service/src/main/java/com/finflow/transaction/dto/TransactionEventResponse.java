package com.finflow.transaction.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * One entry of a transaction's event history, read from the transactional outbox.
 *
 * @param eventId     unique event id; the same value was published to Kafka
 * @param eventType   for example {@code TransactionCreated} or {@code TransactionStatusChanged}
 * @param occurredAt  when the state change happened
 * @param publishedAt when Kafka accepted the event, or null while the outbox still holds it
 * @param payload     the event body as stored
 */
public record TransactionEventResponse(
        UUID eventId,
        String eventType,
        Instant occurredAt,
        Instant publishedAt,
        JsonNode payload
) {
}
