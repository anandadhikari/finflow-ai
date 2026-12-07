package com.finflow.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.TraceContext;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.outbox.OutboxEventEntity;
import com.finflow.payment.outbox.OutboxEventRepository;
import com.finflow.payment.outbox.OutboxStatus;
import com.finflow.payment.repository.PaymentAttemptRepository;
import com.finflow.payment.repository.PaymentRepository;
import com.finflow.payment.service.PaymentOrchestrator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end behaviour of the Payment Service against PostgreSQL 16 and Kafka in containers: consume a
 * transaction event, charge through the simulated gateway, publish payment events through the outbox.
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
class PaymentLifecycleIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    private static final KafkaContainer KAFKA = kafkaContainer();

    /**
     * The apache/kafka image refuses a {@code 0.0.0.0} entry in its listener list, which is what the
     * Testcontainers default sets, so the host part is left empty and the image binds every interface.
     */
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
    private PaymentRepository payments;

    @Autowired
    private PaymentAttemptRepository attempts;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @MockitoSpyBean
    private PaymentOrchestrator orchestrator;

    @Test
    void createsAndSettlesAPaymentWhenATransactionIsCreated() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String transactionRef = "TXN-" + UUID.randomUUID();

        sendTransactionCreated(transactionId, transactionRef, "2500.00");

        await("the payment is settled", () -> statusOf(transactionId) == PaymentStatus.SUCCEEDED);
        await("payment events are published", () -> publishedEventTypes(transactionId)
                .containsAll(List.of(EventTypes.PAYMENT_INITIATED, EventTypes.PAYMENT_SUCCEEDED)));

        PaymentEntity payment = payments.findByTransactionId(transactionId).orElseThrow();

        mockMvc.perform(get("/api/v1/payments/{id}", payment.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.payment.transactionRef").value(transactionRef))
                .andExpect(jsonPath("$.payment.amount").value(2500.00))
                .andExpect(jsonPath("$.attempts.length()").value(1))
                .andExpect(jsonPath("$.attempts[0].status").value("SUCCEEDED"));
    }

    @Test
    void appliesADuplicateTransactionEventOnlyOnce() throws Exception {
        UUID transactionId = UUID.randomUUID();
        DomainEvent created = transactionCreated(transactionId, "TXN-" + UUID.randomUUID(), "180.00");

        send(created);
        await("the payment is settled", () -> statusOf(transactionId) == PaymentStatus.SUCCEEDED);
        send(created);
        Thread.sleep(1_000);

        PaymentEntity payment = payments.findByTransactionId(transactionId).orElseThrow();
        assertEquals(1, attempts.findByPaymentIdOrderByAttemptNumberAsc(payment.getId()).size());
    }

    /**
     * "Kafka consumer crashes" from the AGENTS.md failure matrix: the first delivery throws before any
     * write, the error handler retries the record, and the redelivery settles the payment exactly once.
     */
    @Test
    void settlesThePaymentWhenTheConsumerCrashesAndTheEventIsRedelivered() throws Exception {
        UUID transactionId = UUID.randomUUID();
        AtomicInteger deliveries = new AtomicInteger();

        doAnswer(invocation -> {
            DomainEvent event = invocation.getArgument(0);
            boolean isThisTransaction = event.payload().hasNonNull("transactionId")
                    && transactionId.toString().equals(event.payload().get("transactionId").asText());
            if (isThisTransaction
                    && EventTypes.TRANSACTION_CREATED.equals(event.eventType())
                    && deliveries.incrementAndGet() == 1) {
                throw new IllegalStateException("simulated consumer crash");
            }
            return invocation.callRealMethod();
        }).when(orchestrator).handleTransactionEvent(any());

        sendTransactionCreated(transactionId, "TXN-" + UUID.randomUUID(), "120.00");

        await("the redelivered event settles the payment", () -> statusOf(transactionId) == PaymentStatus.SUCCEEDED);
        assertEquals(2, deliveries.get(), "the event must be delivered twice");

        PaymentEntity payment = payments.findByTransactionId(transactionId).orElseThrow();
        assertEquals(1, attempts.findByPaymentIdOrderByAttemptNumberAsc(payment.getId()).size(),
                "the retry must charge only once");
    }

    @Test
    void startsAPaymentByHandAndReusesItOnASecondCall() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String body = """
                {"transactionId":"%s","transactionRef":"%s","customerId":"%s","amount":640.25,"currency":"INR"}
                """.formatted(transactionId, "TXN-" + UUID.randomUUID(), UUID.randomUUID());

        String firstId = paymentId(post("/api/v1/payments/process")
                .contentType(MediaType.APPLICATION_JSON).content(body));
        String secondId = paymentId(post("/api/v1/payments/process")
                .contentType(MediaType.APPLICATION_JSON).content(body));

        assertEquals(firstId, secondId);
        PaymentEntity payment = payments.findById(UUID.fromString(firstId)).orElseThrow();
        assertEquals(1, attempts.findByPaymentIdOrderByAttemptNumberAsc(payment.getId()).size());
    }

    @Test
    void rejectsAnInvalidAmount() throws Exception {
        String body = """
                {"transactionId":"%s","transactionRef":"TXN-1","customerId":"%s","amount":0.00,"currency":"INR"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/v1/payments/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
    }

    @Test
    void returnsTheSharedErrorShapeForAnUnknownPayment() throws Exception {
        UUID unknown = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/payments/{id}", unknown))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void refusesToRetryAPaymentThatDidNotFail() throws Exception {
        UUID transactionId = UUID.randomUUID();
        sendTransactionCreated(transactionId, "TXN-" + UUID.randomUUID(), "75.00");
        await("the payment is settled", () -> statusOf(transactionId) == PaymentStatus.SUCCEEDED);
        PaymentEntity payment = payments.findByTransactionId(transactionId).orElseThrow();

        mockMvc.perform(post("/api/v1/payments/{id}/retry", payment.getId()))
                .andExpect(status().isConflict());
    }

    private String paymentId(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        MvcResult result = mockMvc.perform(request).andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("id").asText();
    }

    private void sendTransactionCreated(UUID transactionId, String transactionRef, String amount) throws Exception {
        send(transactionCreated(transactionId, transactionRef, amount));
    }

    private DomainEvent transactionCreated(UUID transactionId, String transactionRef, String amount) {
        return new DomainEvent(
                UUID.randomUUID(),
                EventTypes.TRANSACTION_CREATED,
                transactionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new TransactionCreatedPayload(
                        transactionId, transactionRef, UUID.randomUUID(),
                        new BigDecimal(amount), "INR", "UPI")));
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

    private List<String> publishedEventTypes(UUID transactionId) {
        Optional<PaymentEntity> payment = payments.findByTransactionId(transactionId);
        if (payment.isEmpty()) {
            return List.of();
        }
        return outboxEvents.findAll().stream()
                .filter(event -> event.getAggregateId().equals(payment.get().getId()))
                .filter(event -> event.getStatus() == OutboxStatus.PUBLISHED)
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
