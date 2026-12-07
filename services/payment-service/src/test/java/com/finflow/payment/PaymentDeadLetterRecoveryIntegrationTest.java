package com.finflow.payment;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.TraceContext;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.payment.entity.PaymentAttemptEntity;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.gateway.GatewayRequest;
import com.finflow.payment.gateway.GatewayTimeoutException;
import com.finflow.payment.gateway.PaymentGatewayClient;
import com.finflow.payment.repository.PaymentAttemptRepository;
import com.finflow.payment.repository.PaymentRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Recovery of a payment the automatic path gave up on.
 *
 * <p>The gateway keeps timing out (a spy forces it, because the simulator only fails first attempts), the
 * attempt budget of 2 is spent inside the delivery, the Kafka retries are exhausted and the event is
 * dead-lettered into {@code transaction-events.DLT}. The payment is left {@code PENDING} with its budget spent —
 * before this test existed the only way out of that state was manual DLT tooling.
 *
 * <p>{@code POST /api/v1/payments/{id}/retry} charges such a payment again on a new attempt. An operator retry
 * is not bounded by the budget the automatic path already burned, so it uses attempt 3; the gateway answers,
 * the payment settles {@code SUCCEEDED}, and the attempt history keeps the failed automatic attempt next to the
 * successful manual one.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.payment.gateway.decline-percent=0",
        "finflow.payment.gateway.timeout-percent=0",
        "finflow.payment.gateway.max-attempts=2",
        "finflow.outbox.poll-interval-ms=200",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class PaymentDeadLetterRecoveryIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(60);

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

    /** Fails the gateway until the event has been dead-lettered, then lets the real simulator answer. */
    private final AtomicBoolean gatewayFailing = new AtomicBoolean(true);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private PaymentAttemptRepository attempts;

    @MockitoSpyBean
    private PaymentGatewayClient gateway;

    @Test
    void retriesThroughTheApiAPaymentThatWasParkedAfterItsEventDeadLettered() throws Exception {
        doAnswer(invocation -> {
            if (gatewayFailing.get()) {
                GatewayRequest request = invocation.getArgument(0);
                throw new GatewayTimeoutException(request.idempotencyKey());
            }
            return invocation.callRealMethod();
        }).when(gateway).charge(any());

        UUID transactionId = UUID.randomUUID();
        send(transactionCreated(transactionId, "TXN-" + UUID.randomUUID()));

        await("the event is dead-lettered", () -> deadLettered(transactionId));

        PaymentEntity parked = payments.findByTransactionId(transactionId).orElseThrow();
        assertEquals(PaymentStatus.PENDING, parked.getStatus(),
                "an exhausted automatic path must leave the payment pending, not failed");
        assertEquals(2, parked.getAttemptNumber(), "the automatic budget of 2 was spent");
        List<PaymentAttemptEntity> beforeRetry =
                attempts.findByPaymentIdOrderByAttemptNumberAsc(parked.getId());
        assertEquals(1, beforeRetry.size(), "the first timeout is audited");
        assertEquals("GATEWAY_TIMEOUT", beforeRetry.get(0).getResponsePayload().get("failureCode").asText());

        gatewayFailing.set(false);

        mockMvc.perform(post("/api/v1/payments/{id}/retry", parked.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.failureCode").value(nullValue()))
                .andExpect(jsonPath("$.attemptNumber").value(3));

        mockMvc.perform(get("/api/v1/payments/{id}", parked.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempts.length()").value(2))
                .andExpect(jsonPath("$.attempts[0].status").value("FAILED"))
                .andExpect(jsonPath("$.attempts[0].attemptNumber").value(1))
                .andExpect(jsonPath("$.attempts[1].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempts[1].attemptNumber").value(3));

        assertEquals(PaymentStatus.SUCCEEDED,
                payments.findByTransactionId(transactionId).orElseThrow().getStatus());
    }

    /** Polls the dead-letter topic for this transaction's record. */
    private boolean deadLettered(UUID transactionId) {
        Map<String, Object> properties = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-check-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(List.of(KafkaTopics.deadLetterTopic(KafkaTopics.TRANSACTION_EVENTS)));
            Instant deadline = Instant.now().plusSeconds(40);
            while (Instant.now().isBefore(deadline)) {
                for (var record : consumer.poll(Duration.ofSeconds(1))) {
                    if (record.value() != null && record.value().contains(transactionId.toString())) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static DomainEvent transactionCreated(UUID transactionId, String transactionRef) {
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
