package com.finflow.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.TraceContext;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.payment.entity.PaymentAttemptEntity;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.outbox.OutboxEventEntity;
import com.finflow.payment.outbox.OutboxEventRepository;
import com.finflow.payment.repository.PaymentAttemptRepository;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * "Payment gateway timeout" on the event-driven path, which is the one under load.
 *
 * <p>The simulator times out on <em>every</em> first attempt, so this exercises exactly the case that used to
 * be unrecoverable: the first delivery times out, the Kafka error handler retries the record, and because a
 * transient failure advances the attempt number, the retry is attempt 2 — which the simulator approves. The
 * payment settles {@code SUCCEEDED} on its own, and it is never recorded as {@code FAILED} for an
 * infrastructure reason.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.payment.gateway.decline-percent=0",
        "finflow.payment.gateway.timeout-percent=100",
        "finflow.outbox.poll-interval-ms=200",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class PaymentTransientFailureIntegrationTest {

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
    private ObjectMapper objectMapper;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private PaymentAttemptRepository attempts;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Test
    void retriesATimedOutAttemptAsANewAttemptAndSettlesThePayment() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String transactionRef = "TXN-" + UUID.randomUUID();

        send(transactionCreated(transactionId, transactionRef));

        await("the retried payment settles", () -> statusOf(transactionId) == PaymentStatus.SUCCEEDED);

        PaymentEntity payment = payments.findByTransactionId(transactionId).orElseThrow();
        assertEquals(2, payment.getAttemptNumber(), "a retry must be a new gateway attempt");
        assertEquals(PaymentStatus.SUCCEEDED, payment.getStatus());

        List<PaymentAttemptEntity> stored =
                attempts.findByPaymentIdOrderByAttemptNumberAsc(payment.getId());
        assertEquals(2, stored.size(), "the timeout and the successful retry are both audited");
        assertEquals(1, stored.get(0).getAttemptNumber());
        assertEquals("GATEWAY_TIMEOUT", stored.get(0).getResponsePayload().get("failureCode").asText());
        assertEquals(2, stored.get(1).getAttemptNumber());
        assertEquals("SUCCEEDED", stored.get(1).getStatus().name());

        List<String> published = publishedEventTypes(payment.getId());
        assertTrue(published.contains(EventTypes.PAYMENT_SUCCEEDED), () -> "published events: " + published);
        assertFalse(published.contains(EventTypes.PAYMENT_FAILED),
                "an infrastructure failure must not publish a payment failure");
    }

    private DomainEvent transactionCreated(UUID transactionId, String transactionRef) {
        return new DomainEvent(
                UUID.randomUUID(),
                EventTypes.TRANSACTION_CREATED,
                transactionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new TransactionCreatedPayload(
                        transactionId, transactionRef, UUID.randomUUID(),
                        new BigDecimal("2500.00"), "INR", "UPI")));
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

    private List<String> publishedEventTypes(UUID paymentId) {
        return outboxEvents.findAll().stream()
                .filter(event -> event.getAggregateId().equals(paymentId))
                .map(OutboxEventEntity::getEventType)
                .toList();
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
