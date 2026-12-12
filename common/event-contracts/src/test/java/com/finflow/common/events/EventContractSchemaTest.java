package com.finflow.common.events;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wire-contract tests for every published event. Each fixture is a complete {@link DomainEvent} envelope checked
 * into {@code src/test/resources/contracts}; it is parsed with the canonical mapper and its payload is serialized
 * again. The payload trees must match exactly, so renaming, adding or removing a payload field fails here before
 * a producer and a consumer can drift apart.
 *
 * <p>This is the schema-test half of the consumer-driven contract requirement (ADR 0017); no Pact broker is
 * needed because both sides share {@code common/event-contracts}.
 */
class EventContractSchemaTest {

    /** Fixture file, event type and the payload record consumers bind it to. */
    private record Fixture(String file, String eventType, Class<?> payloadType) {
    }

    private static final List<Fixture> FIXTURES = List.of(
            new Fixture("transaction-created.json", EventTypes.TRANSACTION_CREATED,
                    TransactionCreatedPayload.class),
            new Fixture("transaction-status-changed.json", EventTypes.TRANSACTION_STATUS_CHANGED,
                    TransactionStatusChangedPayload.class),
            new Fixture("transaction-cancelled.json", EventTypes.TRANSACTION_CANCELLED,
                    TransactionStatusChangedPayload.class),
            new Fixture("payment-initiated.json", EventTypes.PAYMENT_INITIATED, PaymentEventPayload.class),
            new Fixture("payment-succeeded.json", EventTypes.PAYMENT_SUCCEEDED, PaymentEventPayload.class),
            new Fixture("payment-failed.json", EventTypes.PAYMENT_FAILED, PaymentEventPayload.class),
            new Fixture("refund-requested.json", EventTypes.REFUND_REQUESTED, RefundRequestedPayload.class),
            new Fixture("payment-refunded.json", EventTypes.PAYMENT_REFUNDED, PaymentEventPayload.class),
            new Fixture("reconciliation-exception-opened.json", EventTypes.RECONCILIATION_EXCEPTION_OPENED,
                    ReconciliationExceptionOpenedPayload.class),
            new Fixture("settlement-batch-completed.json", EventTypes.SETTLEMENT_BATCH_COMPLETED,
                    SettlementBatchCompletedPayload.class),
            new Fixture("notification-sent.json", EventTypes.NOTIFICATION_SENT,
                    NotificationReceiptPayload.class),
            new Fixture("notification-delivery-failed.json", EventTypes.NOTIFICATION_DELIVERY_FAILED,
                    NotificationReceiptPayload.class)
    );

    @Test
    void everyFixtureParsesAndItsPayloadRoundTripsUnchanged() throws IOException {
        for (Fixture fixture : FIXTURES) {
            DomainEvent event = DomainEventMapper.read(read(fixture.file()));

            assertEquals(fixture.eventType(), event.eventType(), fixture.file() + ": event type changed");
            assertNotNull(event.aggregateId(), fixture.file() + ": aggregate id is required");

            Object payload = DomainEventMapper.mapper().treeToValue(event.payload(), fixture.payloadType());
            assertNotNull(payload, fixture.file() + ": payload must bind to " + fixture.payloadType().getSimpleName());

            JsonNode serialized = DomainEventMapper.toPayload(payload);
            assertEquals(event.payload(), serialized,
                    fixture.file() + ": the payload wire shape changed");
        }
    }

    @Test
    void everyDeclaredEventTypeHasAFixture() {
        Set<String> declared = Arrays.stream(EventTypes.class.getDeclaredFields())
                .filter(field -> Modifier.isStatic(field.getModifiers()))
                .filter(field -> field.getType() == String.class)
                .map(EventContractSchemaTest::readConstant)
                .collect(Collectors.toSet());

        Set<String> covered = FIXTURES.stream()
                .map(Fixture::eventType)
                .collect(Collectors.toSet());

        assertEquals(declared, covered,
                "add a fixture under src/test/resources/contracts for every new event type");
        assertTrue(covered.stream().noneMatch(String::isBlank), "event type names must not be blank");
    }

    @Test
    void theEnvelopeRejectsAnUnknownField() {
        String json = """
                {"eventId":"11111111-1111-4111-8111-111111111111","eventType":"TransactionCreated",
                 "aggregateId":"22222222-2222-4222-8222-222222222222","occurredAt":"2026-12-09T10:15:30Z",
                 "trace":{"traceId":"0123456789abcdef0123456789abcdef","spanId":"0123456789abcdef"},
                 "payload":{},"unexpected":"value"}
                """;

        try {
            DomainEventMapper.read(json);
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("unexpected")
                            || expected.getCause() != null,
                    "the failure should come from the unknown envelope field");
            return;
        }
        throw new AssertionError("an unknown envelope field must be rejected");
    }

    @Test
    void everyFixtureUsesTheSameEnvelopeFieldNames() throws IOException {
        for (Fixture fixture : FIXTURES) {
            JsonNode event = DomainEventMapper.mapper().readTree(read(fixture.file()));
            Map<String, Boolean> fields = new LinkedHashMap<>();
            event.fieldNames().forEachRemaining(name -> fields.put(name, true));

            assertEquals(Set.of("eventId", "eventType", "aggregateId", "occurredAt", "trace", "payload"),
                    fields.keySet(), fixture.file() + ": envelope fields changed");
        }
    }

    private static String readConstant(Field field) {
        try {
            return (String) field.get(null);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException("Cannot read " + field.getName(), exception);
        }
    }

    private static String read(String file) throws IOException {
        try (InputStream stream = EventContractSchemaTest.class.getResourceAsStream("/contracts/" + file)) {
            assertNotNull(stream, "missing fixture " + file);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
