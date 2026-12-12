package com.finflow.payment;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.RefundRequestedPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.outbox.OutboxEventEntity;
import com.finflow.payment.outbox.OutboxEventRepository;
import com.finflow.payment.outbox.OutboxStatus;
import com.finflow.payment.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Compensation half of the saga: a {@code RefundRequested} event refunds an already settled payment, records the
 * refund on the payment and publishes {@code PaymentRefunded}. A redelivered request must not refund twice.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.payment.gateway.decline-percent=0",
        "finflow.payment.gateway.timeout-percent=0",
        "finflow.outbox.poll-interval-ms=200",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class PaymentRefundIntegrationTest {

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
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Test
    void refundsASettledPaymentOnceAndPublishesTheRefund() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String transactionRef = "TXN-" + UUID.randomUUID();
        sendTransactionCreated(transactionId, transactionRef, "2500.00");
        await("the payment is settled", () -> statusOf(transactionId) == PaymentStatus.SUCCEEDED);

        PaymentEntity payment = payments.findByTransactionId(transactionId).orElseThrow();
        DomainEvent requested = refundRequested(transactionId, transactionRef, "2500.00");

        send(requested);
        await("the payment is refunded", () -> statusOf(transactionId) == PaymentStatus.REFUNDED);
        await("the refund event is published", () -> publishedRefundEvents(payment.getId()) == 1);

        PaymentEntity refunded = payments.findByTransactionId(transactionId).orElseThrow();
        assertNotNull(refunded.getRefundedAt());
        assertEquals(refunded.getGatewayReference() + "-R", refunded.getRefundReference());

        mockMvc.perform(get("/api/v1/payments/{id}", payment.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.status").value("REFUNDED"))
                .andExpect(jsonPath("$.payment.refundedAt").isNotEmpty())
                .andExpect(jsonPath("$.payment.refundReference").value(refunded.getRefundReference()));

        send(requested);
        Thread.sleep(1_000);
        assertEquals(1, publishedRefundEvents(payment.getId()),
                "a redelivered refund request must not publish a second PaymentRefunded");
    }

    private void sendTransactionCreated(UUID transactionId, String transactionRef, String amount) throws Exception {
        send(new DomainEvent(
                UUID.randomUUID(),
                EventTypes.TRANSACTION_CREATED,
                transactionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new TransactionCreatedPayload(
                        transactionId, transactionRef, UUID.randomUUID(),
                        new BigDecimal(amount), "INR", "UPI"))));
    }

    private DomainEvent refundRequested(UUID transactionId, String transactionRef, String amount) {
        return new DomainEvent(
                UUID.randomUUID(),
                EventTypes.REFUND_REQUESTED,
                transactionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new RefundRequestedPayload(
                        transactionId, transactionRef, new BigDecimal(amount), "INR",
                        "Transaction cancelled before the payment settled")));
    }

    private void send(DomainEvent event) throws Exception {
        kafkaTemplate.send(KafkaTopics.TRANSACTION_EVENTS, event.aggregateId().toString(),
                DomainEventMapper.write(event)).get(10, TimeUnit.SECONDS);
    }

    private PaymentStatus statusOf(UUID transactionId) {
        return payments.findByTransactionId(transactionId)
                .map(PaymentEntity::getStatus)
                .orElse(null);
    }

    private long publishedRefundEvents(UUID paymentId) {
        return outboxEvents.findAll().stream()
                .filter(event -> event.getAggregateId().equals(paymentId))
                .filter(event -> EventTypes.PAYMENT_REFUNDED.equals(event.getEventType()))
                .filter(event -> event.getStatus() == OutboxStatus.PUBLISHED)
                .count();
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
