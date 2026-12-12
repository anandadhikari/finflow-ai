package com.finflow.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.PaymentEventPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.transaction.outbox.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Saga compensation for a payment that settles after its transaction was cancelled: the transaction publishes
 * {@code RefundRequested}, stays {@code CANCELLED}, and records {@code refundedAt} when {@code PaymentRefunded}
 * arrives. A redelivered success must not request a second refund.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.outbox.poll-interval-ms=200",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class RefundCompensationIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    private static final KafkaContainer KAFKA = kafkaContainer();

    private static KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse("apache/kafka:3.9.0"))
                .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,BROKER://:9093,CONTROLLER://:9094");
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Test
    void requestsARefundForASettlementAfterCancellationAndRecordsIt() throws Exception {
        UUID transactionId = UUID.fromString(
                createTransaction("900.00").get("id").asText());

        mockMvc.perform(post("/api/v1/transactions/{id}/cancel", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        UUID paymentId = UUID.randomUUID();
        DomainEvent succeeded = paymentEvent(EventTypes.PAYMENT_SUCCEEDED, paymentId, transactionId, "SUCCEEDED");
        send(succeeded);

        await("the transaction requests a refund", () -> outboxEvents
                .findByAggregateIdOrderByCreatedAtAsc(transactionId).stream()
                .anyMatch(event -> EventTypes.REFUND_REQUESTED.equals(event.getEventType())));
        assertEquals("CANCELLED", transaction(transactionId).get("status").asText());
        assertNull(refundedAt(transactionId));

        send(paymentEvent(EventTypes.PAYMENT_REFUNDED, paymentId, transactionId, "REFUNDED"));
        await("the transaction records the refund", () -> hasRefund(transactionId));

        JsonNode afterRefund = transaction(transactionId);
        assertEquals("CANCELLED", afterRefund.get("status").asText());
        assertEquals(true, afterRefund.hasNonNull("refundedAt"));

        send(succeeded);
        Thread.sleep(1_000);
        long refundRequests = outboxEvents.findByAggregateIdOrderByCreatedAtAsc(transactionId).stream()
                .filter(event -> EventTypes.REFUND_REQUESTED.equals(event.getEventType()))
                .count();
        assertEquals(1, refundRequests, "a redelivered success must not request a second refund");
    }

    @Test
    void refundsASettledTransactionAndRejectsASecondRefund() throws Exception {
        UUID transactionId = UUID.fromString(createTransaction("450.00").get("id").asText());
        UUID paymentId = UUID.randomUUID();

        send(paymentEvent(EventTypes.PAYMENT_SUCCEEDED, paymentId, transactionId, "SUCCEEDED"));
        await("the transaction settles", () -> transactionStatus(transactionId).equals("SUCCESS"));

        mockMvc.perform(post("/api/v1/transactions/{id}/refund", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        await("the refund is requested", () -> outboxEvents
                .findByAggregateIdOrderByCreatedAtAsc(transactionId).stream()
                .anyMatch(event -> EventTypes.REFUND_REQUESTED.equals(event.getEventType())));

        send(paymentEvent(EventTypes.PAYMENT_REFUNDED, paymentId, transactionId, "REFUNDED"));
        await("the refund is recorded", () -> hasRefund(transactionId));

        mockMvc.perform(post("/api/v1/transactions/{id}/refund", transactionId))
                .andExpect(status().isConflict());
    }

    private String transactionStatus(UUID transactionId) {
        try {
            return transaction(transactionId).get("status").asText();
        } catch (Exception unreadable) {
            return "UNREADABLE";
        }
    }

    private JsonNode createTransaction(String amount) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/transactions")
                        .header("Idempotency-Key", "refund-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"%s","amount":%s,"currency":"INR","paymentMethod":"UPI"}
                                """.formatted(UUID.randomUUID(), amount)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode transaction(UUID transactionId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/transactions/{id}", transactionId))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String refundedAt(UUID transactionId) throws Exception {
        JsonNode node = transaction(transactionId).get("refundedAt");
        return node == null || node.isNull() ? null : node.asText();
    }

    private boolean hasRefund(UUID transactionId) {
        try {
            return refundedAt(transactionId) != null;
        } catch (Exception unreadable) {
            return false;
        }
    }

    private DomainEvent paymentEvent(String eventType, UUID paymentId, UUID transactionId, String status) {
        return new DomainEvent(
                UUID.randomUUID(),
                eventType,
                paymentId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new PaymentEventPayload(
                        paymentId, transactionId, "TXN-REFUND", status,
                        new BigDecimal("900.00"), "INR", null, null, 1)));
    }

    private void send(DomainEvent event) throws Exception {
        kafkaTemplate.send(KafkaTopics.PAYMENT_EVENTS, event.payload().get("transactionId").asText(),
                DomainEventMapper.write(event)).get(10, TimeUnit.SECONDS);
    }

    private static void await(String description, BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("Interrupted while waiting for " + description);
            }
        }
        fail("Timed out waiting for " + description);
    }
}
