package com.finflow.common.events;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventPayloadTest {

    @Test
    void keepsTransactionAmountAsAJsonString() {
        TransactionCreatedPayload payload = new TransactionCreatedPayload(
                UUID.randomUUID(), "TXN-1", UUID.randomUUID(), new BigDecimal("2500.00"), "INR", "UPI");

        JsonNode json = DomainEventMapper.toPayload(payload);

        assertTrue(json.get("amount").isTextual());
        assertEquals("2500.00", json.get("amount").asText());
    }

    @Test
    void roundTripsEveryPayloadThroughJson() {
        UUID transactionId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();

        TransactionCreatedPayload created = new TransactionCreatedPayload(
                transactionId, "TXN-2", UUID.randomUUID(), new BigDecimal("99.95"), "USD", "CARD");
        TransactionCreatedPayload restoredCreated =
                DomainEventMapper.readPayload(DomainEventMapper.toPayload(created), TransactionCreatedPayload.class);
        assertEquals(created, restoredCreated);
        assertEquals(new BigDecimal("99.95"), restoredCreated.amount());

        PaymentEventPayload failed = new PaymentEventPayload(
                paymentId, transactionId, "TXN-2", "FAILED", new BigDecimal("99.95"), "USD",
                "CARD_DECLINED", "Issuer declined", 2);
        PaymentEventPayload restoredFailed =
                DomainEventMapper.readPayload(DomainEventMapper.toPayload(failed), PaymentEventPayload.class);
        assertEquals(failed, restoredFailed);
        assertEquals(2, restoredFailed.attemptNumber());

        TransactionStatusChangedPayload changed =
                new TransactionStatusChangedPayload(transactionId, "TXN-2", "PROCESSING");
        assertEquals(changed, DomainEventMapper.readPayload(
                DomainEventMapper.toPayload(changed), TransactionStatusChangedPayload.class));
    }

    @Test
    void ignoresFieldsAddedByANewerProducer() {
        JsonNode json = DomainEventMapper.mapper().createObjectNode()
                .put("transactionId", UUID.randomUUID().toString())
                .put("transactionRef", "TXN-3")
                .put("customerId", UUID.randomUUID().toString())
                .put("amount", "10.00")
                .put("currency", "INR")
                .put("paymentMethod", "UPI")
                .put("riskScore", "0.12");

        TransactionCreatedPayload payload = DomainEventMapper.readPayload(json, TransactionCreatedPayload.class);

        assertEquals("TXN-3", payload.transactionRef());
        assertEquals(new BigDecimal("10.00"), payload.amount());
    }

    @Test
    void createsATraceContextWithStableIdentifierLengths() {
        TraceContext trace = TraceContext.random();

        assertFalse(trace.traceId().isBlank());
        assertEquals(32, trace.traceId().length());
        assertEquals(16, trace.spanId().length());
    }
}
