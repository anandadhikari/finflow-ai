package com.finflow.common.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainEventTest {

    @Test
    void rejectsMissingEnvelopeFields() {
        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-12-06T02:15:00Z");
        TraceContext trace = new TraceContext("4bf92f3577b34da6a3ce929d0e0e4736", "00f067aa0ba902b7");
        JsonNode payload = payload("{\"amount\":\"2500.00\"}");

        assertThrows(IllegalArgumentException.class,
                () -> new DomainEvent(null, "TransactionCreated", aggregateId, occurredAt, trace, payload));
        assertThrows(IllegalArgumentException.class,
                () -> new DomainEvent(eventId, "  ", aggregateId, occurredAt, trace, payload));
        assertThrows(IllegalArgumentException.class,
                () -> new DomainEvent(eventId, "TransactionCreated", null, occurredAt, trace, payload));
        assertThrows(IllegalArgumentException.class,
                () -> new DomainEvent(eventId, "TransactionCreated", aggregateId, null, trace, payload));
        assertThrows(IllegalArgumentException.class,
                () -> new DomainEvent(eventId, "TransactionCreated", aggregateId, occurredAt, null, payload));
        assertThrows(IllegalArgumentException.class,
                () -> new DomainEvent(eventId, "TransactionCreated", aggregateId, occurredAt, trace, null));
    }

    @Test
    void rejectsBlankTraceIds() {
        assertThrows(IllegalArgumentException.class, () -> new TraceContext(" ", "span"));
        assertThrows(IllegalArgumentException.class, () -> new TraceContext("trace", ""));
    }

    @Test
    void roundTripsJsonAndKeepsMonetaryAmountsAsText() throws JsonProcessingException {
        DomainEvent event = sampleEvent();

        DomainEvent restored = DomainEventMapper.read(DomainEventMapper.write(event));

        assertEquals(event, restored);
        assertTrue(restored.payload().get("amount").isTextual());
        assertEquals("2500.00", restored.payload().get("amount").asText());
        assertEquals("INR", restored.payload().get("currency").asText());
    }

    @Test
    void writesInstantAsIso8601() throws JsonProcessingException {
        String json = DomainEventMapper.write(sampleEvent());

        assertTrue(json.contains("\"occurredAt\":\"2026-12-06T02:15:00Z\""));
    }

    @Test
    void rejectsUnknownEnvelopeFields() {
        String json = """
                {
                  "eventId": "11111111-1111-1111-1111-111111111111",
                  "eventType": "TransactionCreated",
                  "aggregateId": "22222222-2222-2222-2222-222222222222",
                  "occurredAt": "2026-12-06T02:15:00Z",
                  "trace": {"traceId": "trace", "spanId": "span"},
                  "payload": {},
                  "status": "SUCCESS"
                }
                """;

        assertThrows(JsonProcessingException.class, () -> DomainEventMapper.read(json));
    }

    @Test
    void rejectsBlankJson() {
        assertThrows(IllegalArgumentException.class, () -> DomainEventMapper.read("  "));
        assertThrows(IllegalArgumentException.class, () -> DomainEventMapper.write(null));
    }

    private static DomainEvent sampleEvent() {
        return new DomainEvent(
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                "TransactionCreated",
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                Instant.parse("2026-12-06T02:15:00Z"),
                new TraceContext("4bf92f3577b34da6a3ce929d0e0e4736", "00f067aa0ba902b7"),
                payload("{\"amount\":\"2500.00\",\"currency\":\"INR\"}")
        );
    }

    private static JsonNode payload(String json) {
        try {
            return DomainEventMapper.mapper().readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
