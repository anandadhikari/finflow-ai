package com.finflow.common.events;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * Envelope for every Kafka event published by a FinFlow service.
 *
 * <p>The payload is opaque JSON. Monetary amounts inside a payload must be JSON strings
 * (for example {@code "2500.00"}) so consumers can parse them as {@code BigDecimal}.
 * This type does not interpret or authorize financial state.
 *
 * @param eventId     unique id of this event; consumers dedupe on it
 * @param eventType   stable name such as {@code TransactionCreated}
 * @param aggregateId id of the business aggregate that changed
 * @param occurredAt  when the state change happened, UTC
 * @param trace       trace context of the publisher
 * @param payload     event body; use an empty object when there is no body
 */
public record DomainEvent(
        UUID eventId,
        String eventType,
        UUID aggregateId,
        Instant occurredAt,
        TraceContext trace,
        JsonNode payload
) {

    public DomainEvent {
        if (eventId == null) {
            throw new IllegalArgumentException("eventId must not be null");
        }
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType must not be blank");
        }
        if (aggregateId == null) {
            throw new IllegalArgumentException("aggregateId must not be null");
        }
        if (occurredAt == null) {
            throw new IllegalArgumentException("occurredAt must not be null");
        }
        if (trace == null) {
            throw new IllegalArgumentException("trace must not be null");
        }
        if (payload == null || payload.isNull()) {
            throw new IllegalArgumentException("payload must not be null");
        }
    }
}
