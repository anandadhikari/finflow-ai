package com.finflow.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.PaymentEventPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.security.FinflowRoles;
import com.finflow.security.JwtIssuer;
import com.finflow.transaction.outbox.OutboxEventEntity;
import com.finflow.transaction.outbox.OutboxEventRepository;
import com.finflow.transaction.outbox.OutboxStatus;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the real controller, service, Flyway migrations, outbox publisher and consumers against
 * PostgreSQL 16 and a Kafka broker in containers. Skipped automatically without a Docker daemon.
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
class TransactionIntegrationTest {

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
    private OutboxEventRepository outboxEvents;

    @Autowired
    private JwtIssuer jwtIssuer;

    @Test
    void createsAndReadsATransaction() throws Exception {
        UUID customerId = UUID.randomUUID();

        JsonNode created = createTransaction(customerId, "2500.00", uniqueKey(), 201);

        mockMvc.perform(get("/api/v1/transactions/{id}", created.get("id").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionRef").value(created.get("transactionRef").asText()))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.amount").value(2500.00))
                .andExpect(jsonPath("$.currency").value("INR"));
    }

    @Test
    void replayingAnIdempotencyKeyReturnsTheOriginalTransaction() throws Exception {
        UUID customerId = UUID.randomUUID();
        String key = uniqueKey();

        JsonNode first = createTransaction(customerId, "1250.50", key, 201);
        JsonNode second = createTransaction(customerId, "1250.50", key, 200);

        assertEquals(first.get("id").asText(), second.get("id").asText());
        mockMvc.perform(get("/api/v1/transactions").param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void aKeyReusedByAnotherCustomerCreatesASeparateTransaction() throws Exception {
        String key = uniqueKey();

        JsonNode first = createTransaction(UUID.randomUUID(), "99.00", key, 201);
        JsonNode second = createTransaction(UUID.randomUUID(), "99.00", key, 201);

        assertNotEquals(first.get("id").asText(), second.get("id").asText());
    }

    @Test
    void rejectsANonPositiveAmount() throws Exception {
        mockMvc.perform(post("/api/v1/transactions")
                        .header("Idempotency-Key", uniqueKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(UUID.randomUUID(), "0.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
    }

    @Test
    void requiresTheIdempotencyKeyHeader() throws Exception {
        mockMvc.perform(post("/api/v1/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(UUID.randomUUID(), "10.00")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cancelsACreatedTransactionAndRejectsASecondCancel() throws Exception {
        JsonNode created = createTransaction(UUID.randomUUID(), "500.00", uniqueKey(), 201);
        String id = created.get("id").asText();

        mockMvc.perform(post("/api/v1/transactions/{id}/cancel", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(post("/api/v1/transactions/{id}/cancel", id))
                .andExpect(status().isConflict());
    }

    @Test
    void searchesWithPaginationAndStatusFilter() throws Exception {
        UUID customerId = UUID.randomUUID();
        createTransaction(customerId, "10.00", uniqueKey(), 201);
        createTransaction(customerId, "20.00", uniqueKey(), 201);

        mockMvc.perform(get("/api/v1/transactions")
                        .param("customerId", customerId.toString())
                        .param("status", "CREATED")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void returnsTheSharedErrorShapeForAnUnknownTransaction() throws Exception {
        UUID unknown = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/transactions/{id}", unknown))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.path").value("/api/v1/transactions/" + unknown));
    }

    @Test
    void recordsTheCreatedEventInTheOutboxAndPublishesItToKafka() throws Exception {
        JsonNode created = createTransaction(UUID.randomUUID(), "750.00", uniqueKey(), 201);
        UUID transactionId = UUID.fromString(created.get("id").asText());

        await("the created event is published", () -> outboxEvents
                .findByAggregateIdOrderByCreatedAtAsc(transactionId).stream()
                .anyMatch(event -> EventTypes.TRANSACTION_CREATED.equals(event.getEventType())
                        && event.getStatus() == OutboxStatus.PUBLISHED));

        mockMvc.perform(get("/api/v1/transactions/{id}/events", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventType").value(EventTypes.TRANSACTION_CREATED))
                .andExpect(jsonPath("$[0].payload.amount").value("750.00"))
                .andExpect(jsonPath("$[0].publishedAt").isNotEmpty());
    }

    @Test
    void movesTheTransactionToProcessingAndThenSuccessOnPaymentEvents() throws Exception {
        UUID transactionId = UUID.fromString(
                createTransaction(UUID.randomUUID(), "1800.00", uniqueKey(), 201).get("id").asText());
        UUID paymentId = UUID.randomUUID();

        sendPaymentEvent(EventTypes.PAYMENT_INITIATED, paymentId, transactionId);
        await("the transaction reaches PROCESSING", () -> statusOf(transactionId).equals("PROCESSING"));

        sendPaymentEvent(EventTypes.PAYMENT_SUCCEEDED, paymentId, transactionId);
        await("the transaction reaches SUCCESS", () -> statusOf(transactionId).equals("SUCCESS"));

        List<OutboxEventEntity> history = outboxEvents.findByAggregateIdOrderByCreatedAtAsc(transactionId);
        assertEquals(List.of(EventTypes.TRANSACTION_CREATED, EventTypes.TRANSACTION_STATUS_CHANGED,
                        EventTypes.TRANSACTION_STATUS_CHANGED),
                history.stream().map(OutboxEventEntity::getEventType).toList());
    }

    @Test
    void ignoresADuplicatePaymentEvent() throws Exception {
        UUID transactionId = UUID.fromString(
                createTransaction(UUID.randomUUID(), "640.00", uniqueKey(), 201).get("id").asText());
        UUID paymentId = UUID.randomUUID();

        DomainEvent succeeded = paymentEvent(EventTypes.PAYMENT_SUCCEEDED, paymentId, transactionId);
        send(succeeded);
        send(succeeded);

        await("the transaction reaches SUCCESS", () -> statusOf(transactionId).equals("SUCCESS"));
        await("the duplicate is recorded once", () -> outboxEvents
                .findByAggregateIdOrderByCreatedAtAsc(transactionId).size() == 2);
    }

    private void sendPaymentEvent(String eventType, UUID paymentId, UUID transactionId) throws Exception {
        send(paymentEvent(eventType, paymentId, transactionId));
    }

    private DomainEvent paymentEvent(String eventType, UUID paymentId, UUID transactionId) {
        return new DomainEvent(
                UUID.randomUUID(),
                eventType,
                paymentId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new PaymentEventPayload(
                        paymentId, transactionId, "TXN-INTEGRATION", "SUCCEEDED",
                        new BigDecimal("1800.00"), "INR", null, null, 1)));
    }

    private void send(DomainEvent event) throws Exception {
        kafkaTemplate.send(KafkaTopics.PAYMENT_EVENTS, event.payload().get("transactionId").asText(),
                DomainEventMapper.write(event)).get(10, TimeUnit.SECONDS);
    }

    private String statusOf(UUID transactionId) {
        try {
            MvcResult result = mockMvc.perform(get("/api/v1/transactions/{id}", transactionId))
                    .andReturn();
            return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .get("status").asText();
        } catch (Exception exception) {
            return "UNREADABLE";
        }
    }

    private JsonNode createTransaction(UUID customerId, String amount, String key, int expectedStatus)
            throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/transactions")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(customerId, amount)))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String body(UUID customerId, String amount) {
        return """
                {"customerId":"%s","amount":%s,"currency":"INR","paymentMethod":"UPI"}
                """.formatted(customerId, amount);
    }

    private static String uniqueKey() {
        return "it-" + UUID.randomUUID();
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

    @Test
    void exposesPrometheusMetricsTaggedWithTheServiceName() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("application=\"transaction-service\"")));
    }

    /**
     * Two operators cancelling the same transaction at the same time: one wins, the other is either
     * rejected by the state check or by {@code @Version}. Either way exactly one 200 and one 409.
     */
    @Test
    void resolvesTwoConcurrentCancelsToOneWinner() throws Exception {
        String id = createTransaction(UUID.randomUUID(), "310.00", uniqueKey(), 201).get("id").asText();
        // A real token, because the security context of @WithMockUser is thread-local and these
        // calls run on pool threads.
        String token = jwtIssuer.issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> cancel = () -> {
            start.await();
            return mockMvc.perform(post("/api/v1/transactions/{id}/cancel", id)
                            .header("Authorization", "Bearer " + token))
                    .andReturn().getResponse().getStatus();
        };
        try {
            Future<Integer> first = pool.submit(cancel);
            Future<Integer> second = pool.submit(cancel);
            start.countDown();

            List<Integer> statuses = new ArrayList<>(List.of(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS)));
            Collections.sort(statuses);
            assertEquals(List.of(200, 409), statuses);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void publishesTheCancelEventThroughTheOutbox() throws Exception {
        JsonNode created = createTransaction(UUID.randomUUID(), "42.00", uniqueKey(), 201);
        UUID transactionId = UUID.fromString(created.get("id").asText());

        mockMvc.perform(post("/api/v1/transactions/{id}/cancel", transactionId))
                .andExpect(status().isOk());

        await("the cancel event is published", () -> outboxEvents
                .findByAggregateIdOrderByCreatedAtAsc(transactionId).stream()
                .anyMatch(event -> EventTypes.TRANSACTION_CANCELLED.equals(event.getEventType())
                        && event.getStatus() == OutboxStatus.PUBLISHED));
    }
}
