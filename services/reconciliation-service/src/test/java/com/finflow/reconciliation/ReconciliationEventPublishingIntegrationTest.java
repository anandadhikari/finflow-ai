package com.finflow.reconciliation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.ReconciliationExceptionOpenedPayload;
import com.finflow.common.events.SettlementBatchCompletedPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.common.events.TransactionStatusChangedPayload;
import com.finflow.reconciliation.outbox.OutboxEventRepository;
import com.finflow.reconciliation.outbox.OutboxStatus;
import com.finflow.reconciliation.repository.InternalTransactionRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockMultipartFile;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A run that opens an exception must announce it on {@code reconciliation-events} through the outbox, with the
 * facts the matcher recorded, exactly once. Re-running a completed batch must not publish it again.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        "finflow.outbox.poll-interval-ms=200",
        "finflow.outbox.max-publish-attempts=5"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class ReconciliationEventPublishingIntegrationTest {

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
    private InternalTransactionRepository internalTransactions;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Test
    void publishesOneEventForTheOpenedException() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String reference = "TXN-EVT-" + suffix;
        UUID transactionId = UUID.randomUUID();

        send(transactionCreated(transactionId, reference, "200.00"));
        sendStatusChange(transactionId, reference, "SUCCESS");
        await("the projection sees the settled transaction", () -> internalTransactions
                .findByTransactionRef(reference)
                .map(transaction -> "SUCCESS".equals(transaction.getStatus()))
                .orElse(false));

        String csv = """
                external_reference,transaction_reference,amount,currency,settlement_status
                SET-1,%s,199.00,INR,SETTLED
                """.formatted(reference);
        JsonNode batch = upload(csv);
        String batchId = batch.get("id").asText();

        JsonNode summary = run(batchId);
        assertEquals(1, summary.get("exceptionsCreated").asInt());

        DomainEvent event = consumeEventForBatch(batchId);
        ReconciliationExceptionOpenedPayload payload =
                DomainEventMapper.readPayload(event.payload(), ReconciliationExceptionOpenedPayload.class);

        assertEquals(EventTypes.RECONCILIATION_EXCEPTION_OPENED, event.eventType());
        assertEquals(payload.exceptionId(), event.aggregateId());
        assertEquals(UUID.fromString(batchId), payload.batchId());
        assertEquals(batch.get("batchReference").asText(), payload.batchReference());
        assertEquals(reference, payload.transactionReference());
        assertEquals("AMOUNT_MISMATCH", payload.category());
        assertEquals("HIGH", payload.severity());
        assertEquals(0, new BigDecimal("200.00").compareTo(payload.expectedAmount()));
        assertEquals(0, new BigDecimal("199.00").compareTo(payload.actualAmount()));

        await("the event is marked PUBLISHED", () -> outboxEvents
                .findByAggregateIdOrderByCreatedAtAsc(payload.exceptionId()).stream()
                .anyMatch(row -> row.getStatus() == OutboxStatus.PUBLISHED));

        DomainEvent settlement = consumeSettlementEvent(batchId);
        SettlementBatchCompletedPayload settlementPayload =
                DomainEventMapper.readPayload(settlement.payload(), SettlementBatchCompletedPayload.class);
        assertEquals(EventTypes.SETTLEMENT_BATCH_COMPLETED, settlement.eventType());
        assertEquals(UUID.fromString(batchId), settlementPayload.batchId());
        assertEquals(1, settlementPayload.totalRecords());
        assertEquals(0, settlementPayload.matchedRecords());
        assertEquals(1, settlementPayload.unmatchedRecords());
        assertEquals(1, settlementPayload.exceptionsOpened());

        // A second run returns the stored summary and must not create or publish another event.
        JsonNode secondRun = run(batchId);
        assertEquals(0, secondRun.get("exceptionsCreated").asInt());
        assertEquals(1, outboxEvents.findByAggregateIdOrderByCreatedAtAsc(payload.exceptionId()).size());
        assertFalse(outboxEvents.findByAggregateIdOrderByCreatedAtAsc(payload.exceptionId()).stream()
                .anyMatch(row -> row.getStatus() == OutboxStatus.FAILED));
    }

    private DomainEvent consumeSettlementEvent(String batchId) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "settlement-test-" + UUID.randomUUID());
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(List.of(KafkaTopics.SETTLEMENT_EVENTS));
            Instant deadline = Instant.now().plus(TIMEOUT);
            while (Instant.now().isBefore(deadline)) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    DomainEvent event = DomainEventMapper.read(record.value());
                    if (EventTypes.SETTLEMENT_BATCH_COMPLETED.equals(event.eventType())
                            && batchId.equals(event.payload().path("batchId").asText())) {
                        return event;
                    }
                }
            }
        } catch (Exception failure) {
            throw new IllegalStateException("Could not consume settlement-events", failure);
        }
        fail("Timed out waiting for a SettlementBatchCompleted event for batch " + batchId);
        return null;
    }

    private DomainEvent consumeEventForBatch(String batchId) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(List.of(KafkaTopics.RECONCILIATION_EVENTS));
            Instant deadline = Instant.now().plus(TIMEOUT);
            while (Instant.now().isBefore(deadline)) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    DomainEvent event = DomainEventMapper.read(record.value());
                    if (EventTypes.RECONCILIATION_EXCEPTION_OPENED.equals(event.eventType())
                            && batchId.equals(event.payload().path("batchId").asText())) {
                        return event;
                    }
                }
            }
        } catch (Exception failure) {
            throw new IllegalStateException("Could not consume reconciliation-events", failure);
        }
        fail("Timed out waiting for a ReconciliationExceptionOpened event for batch " + batchId);
        return null;
    }

    private JsonNode upload(String csv) throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/v1/settlements/upload")
                        .file(new MockMultipartFile("file", "settlement.csv", "text/csv",
                                csv.getBytes(StandardCharsets.UTF_8)))
                        .param("source", "GATEWAY_CSV")
                        .param("businessDate", LocalDate.now(ZoneOffset.UTC).toString()))
                .andExpect(status().isCreated())
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode run(String batchId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/reconciliation/run")
                        .contentType("application/json")
                        .content("{\"batchId\":\"%s\"}".formatted(batchId)))
                .andExpect(status().isOk())
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private DomainEvent transactionCreated(UUID transactionId, String reference, String amount) {
        return new DomainEvent(
                UUID.randomUUID(),
                EventTypes.TRANSACTION_CREATED,
                transactionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new TransactionCreatedPayload(
                        transactionId, reference, UUID.randomUUID(),
                        new BigDecimal(amount), "INR", "UPI")));
    }

    private void sendStatusChange(UUID transactionId, String reference, String status) throws Exception {
        send(new DomainEvent(
                UUID.randomUUID(),
                EventTypes.TRANSACTION_STATUS_CHANGED,
                transactionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(
                        new TransactionStatusChangedPayload(transactionId, reference, status))));
    }

    private void send(DomainEvent event) throws Exception {
        kafkaTemplate.send(KafkaTopics.TRANSACTION_EVENTS, event.aggregateId().toString(),
                DomainEventMapper.write(event)).get(10, TimeUnit.SECONDS);
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception exception) {
            throw new IllegalStateException("Unreadable response", exception);
        }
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
