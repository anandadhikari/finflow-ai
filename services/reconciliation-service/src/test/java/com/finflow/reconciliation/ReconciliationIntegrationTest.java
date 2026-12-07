package com.finflow.reconciliation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.TraceContext;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.common.events.TransactionStatusChangedPayload;
import com.finflow.reconciliation.repository.InternalTransactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Drives the real service against PostgreSQL 16 and Kafka: transaction events build the internal projection,
 * a settlement file is ingested, matched and recorded, and a re-run stays idempotent.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class ReconciliationIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final String SOURCE = "GATEWAY_CSV";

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

    @Test
    void buildsTheProjectionFromEventsAndKeepsItIdempotent() throws Exception {
        String suffix = suffix();
        UUID transactionId = UUID.randomUUID();
        String reference = "TXN-PROJ-" + suffix;
        DomainEvent created = transactionCreated(transactionId, reference, "100.00");

        send(created);
        send(created);
        sendStatusChange(transactionId, reference, "SUCCESS");

        await("the projection sees the transaction as settled", () -> internalTransactions
                .findByTransactionRef(reference)
                .map(transaction -> "SUCCESS".equals(transaction.getStatus()))
                .orElse(false));
        assertEquals(1, internalTransactions.findAll().stream()
                .filter(transaction -> reference.equals(transaction.getTransactionRef()))
                .count());
    }

    @Test
    void ingestsAndReconcilesABatch() throws Exception {
        String suffix = suffix();
        LocalDate businessDate = LocalDate.now(ZoneOffset.UTC);

        String matched = "TXN-MATCHED-" + suffix;
        String mismatched = "TXN-MISMATCH-" + suffix;
        String pendingTransaction = "TXN-PENDING-" + suffix;
        String missingInSettlement = "TXN-NOSETTLEMENT-" + suffix;
        String duplicated = "TXN-DUPLICATE-" + suffix;
        String unknown = "TXN-UNKNOWN-" + suffix;

        sendSettledTransaction(matched, "100.00");
        sendSettledTransaction(mismatched, "200.00");
        sendSettledTransaction(missingInSettlement, "400.00");
        sendSettledTransaction(duplicated, "500.00");
        sendUnsettledTransaction(pendingTransaction, "300.00");

        await("the projection is up to date", () ->
                List.of(matched, mismatched, missingInSettlement, duplicated).stream()
                        .allMatch(reference -> internalTransactions.findByTransactionRef(reference)
                                .map(transaction -> "SUCCESS".equals(transaction.getStatus()))
                                .orElse(false))
                        && internalTransactions.findByTransactionRef(pendingTransaction).isPresent());

        String csv = """
                external_reference,transaction_reference,amount,currency,settlement_status
                SET-1,%s,100.00,INR,SETTLED
                SET-2,%s,199.00,INR,SETTLED
                SET-3,%s,300.00,INR,SETTLED
                SET-4,%s,500.00,INR,SETTLED
                SET-5,%s,500.00,INR,SETTLED
                SET-6,%s,150.00,INR,SETTLED
                """.formatted(matched, mismatched, pendingTransaction, duplicated, duplicated, unknown);

        JsonNode batch = upload(csv, SOURCE, businessDate, 201);
        String batchId = batch.get("id").asText();
        assertEquals(6, batch.get("totalRecords").asInt());
        assertEquals("RECEIVED", batch.get("status").asText());

        JsonNode replay = upload(csv, SOURCE, businessDate, 200);
        assertEquals(batchId, replay.get("id").asText());

        JsonNode summary = run(batchId);
        assertEquals(6, summary.get("totalRecords").asInt());
        assertEquals(1, summary.get("matchedRecords").asInt());
        assertEquals(5, summary.get("unmatchedRecords").asInt());
        assertEquals("COMPLETED", summary.get("status").asText());
        assertEquals(1, summary.at("/findingsByStatus/MATCHED").asInt());
        assertEquals(1, summary.at("/findingsByStatus/AMOUNT_MISMATCH").asInt());
        assertEquals(1, summary.at("/findingsByStatus/MISSING_INTERNAL").asInt());
        assertEquals(2, summary.at("/findingsByStatus/DUPLICATE_SETTLEMENT").asInt());
        assertEquals(1, summary.at("/findingsByStatus/PENDING_TRANSACTION").asInt());
        assertEquals(0, summary.at("/findingsByStatus/PENDING_SETTLEMENT").asInt());
        assertTrue(summary.at("/findingsByStatus/MISSING_IN_SETTLEMENT").asInt()
                >= 1, "the settled transaction without a record must be reported");
        assertTrue(summary.get("exceptionsCreated").asInt() >= 6);

        mockMvc.perform(get("/api/v1/reconciliation/batches/{id}", batchId)
                        .param("matchStatus", "DUPLICATE_SETTLEMENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batch.status").value("COMPLETED"))
                .andExpect(jsonPath("$.results.totalElements").value(2))
                .andExpect(jsonPath("$.results.items[0].matchStatus").value("DUPLICATE_SETTLEMENT"));

        JsonNode missing = mockMvc.perform(get("/api/v1/reconciliation/batches/{id}", batchId)
                        .param("matchStatus", "MISSING_IN_SETTLEMENT")
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString().transform(this::readTree);
        assertTrue(containsReference(missing, missingInSettlement));

        JsonNode secondRun = run(batchId);
        assertEquals(0, secondRun.get("exceptionsCreated").asInt());
        assertEquals(summary.at("/findingsByStatus"), secondRun.at("/findingsByStatus"));
    }

    @Test
    void rejectsAFileWithAnInvalidRow() throws Exception {
        String csv = """
                SET-1,TXN-1,10.00,INR,SETTLED
                SET-2,TXN-2,-5.00,INR,SETTLED
                """;

        mockMvc.perform(multipart("/api/v1/settlements/upload")
                        .file(new MockMultipartFile("file", "settlement.csv", "text/csv",
                                csv.getBytes(StandardCharsets.UTF_8)))
                        .param("source", SOURCE)
                        .param("businessDate", LocalDate.now(ZoneOffset.UTC).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Settlement file is invalid"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value(
                        org.hamcrest.Matchers.containsString("line 2")));
    }

    @Test
    void returnsTheSharedErrorShapeForAnUnknownBatch() throws Exception {
        UUID unknown = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/reconciliation/batches/{id}", unknown))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(post("/api/v1/reconciliation/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"%s\"}".formatted(unknown)))
                .andExpect(status().isNotFound());
    }

    private void sendSettledTransaction(String reference, String amount) throws Exception {
        UUID transactionId = UUID.randomUUID();
        send(transactionCreated(transactionId, reference, amount));
        sendStatusChange(transactionId, reference, "SUCCESS");
    }

    private void sendUnsettledTransaction(String reference, String amount) throws Exception {
        send(transactionCreated(UUID.randomUUID(), reference, amount));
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

    private JsonNode upload(String csv, String source, LocalDate businessDate, int expectedStatus)
            throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/v1/settlements/upload")
                        .file(new MockMultipartFile("file", "settlement.csv", "text/csv",
                                csv.getBytes(StandardCharsets.UTF_8)))
                        .param("source", source)
                        .param("businessDate", businessDate.toString()))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode run(String batchId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/reconciliation/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"%s\"}".formatted(batchId)))
                .andExpect(status().isOk())
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception exception) {
            throw new IllegalStateException("Unreadable response", exception);
        }
    }

    private static boolean containsReference(JsonNode results, String reference) {
        for (JsonNode item : results.at("/results/items")) {
            if (reference.equals(item.get("transactionReference").asText())) {
                return true;
            }
        }
        return false;
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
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
