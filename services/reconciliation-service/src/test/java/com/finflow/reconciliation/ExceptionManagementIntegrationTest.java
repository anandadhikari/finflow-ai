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
import com.finflow.reconciliation.entity.ExceptionStatus;
import com.finflow.reconciliation.repository.ExceptionReopenAuditRepository;
import com.finflow.reconciliation.repository.InternalTransactionRepository;
import com.finflow.reconciliation.repository.ReconciliationExceptionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithAnonymousUser;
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
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exception work queue over PostgreSQL 16 + Kafka: exceptions raised by a run, filtering, and a resolution that
 * records the operator and cannot happen twice.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class ExceptionManagementIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final String OPERATOR = "ops.alice";

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.9.0"))
            .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,BROKER://:9093,CONTROLLER://:9094");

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
    private ReconciliationExceptionRepository exceptions;

    @Autowired
    private ExceptionReopenAuditRepository reopenAudits;

    @Test
    void listsAndResolvesExceptionsOnce() throws Exception {
        String suffix = suffix();
        LocalDate businessDate = LocalDate.now(ZoneOffset.UTC);
        String mismatched = "TXN-EXC-MISMATCH-" + suffix;
        String unknown = "TXN-EXC-UNKNOWN-" + suffix;

        UUID transactionId = UUID.randomUUID();
        send(transactionCreated(transactionId, mismatched, "200.00"));
        send(new DomainEvent(
                UUID.randomUUID(),
                EventTypes.TRANSACTION_STATUS_CHANGED,
                transactionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(
                        new TransactionStatusChangedPayload(transactionId, mismatched, "SUCCESS"))));

        await("the projection sees the transaction as settled", () -> internalTransactions
                .findByTransactionRef(mismatched)
                .map(transaction -> "SUCCESS".equals(transaction.getStatus()))
                .orElse(false));

        String csv = """
                external_reference,transaction_reference,amount,currency,settlement_status
                EXC-1,%s,199.00,INR,SETTLED
                EXC-2,%s,150.00,INR,SETTLED
                """.formatted(mismatched, unknown);

        String batchId = upload(csv, businessDate).get("id").asText();
        run(batchId);

        JsonNode high = list("batchId=" + batchId + "&severity=HIGH");
        assertEquals(2, high.get("totalElements").asInt());
        assertTrue(high.get("items").get(0).get("status").asText().equals("OPEN"));
        assertNotNull(high.get("items").get(0).get("transactionReference").asText());

        JsonNode mismatch = list("batchId=" + batchId + "&category=AMOUNT_MISMATCH");
        assertEquals(1, mismatch.get("totalElements").asInt());
        String exceptionId = mismatch.get("items").get(0).get("id").asText();

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}/assignment", exceptionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignedTo\":\"ops.alice\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedTo").value("ops.alice"));

        String body = "{\"resolutionNotes\":\"Settlement adjustment confirmed with the gateway\"}";
        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}", exceptionId)
                        .header("X-Operator-Id", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedBy").value(OPERATOR))
                .andExpect(jsonPath("$.resolutionNotes").value("Settlement adjustment confirmed with the gateway"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty())
                .andExpect(jsonPath("$.category").value("AMOUNT_MISMATCH"));

        mockMvc.perform(get("/api/v1/reconciliation/exceptions/{id}", exceptionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchStatus").value("AMOUNT_MISMATCH"))
                .andExpect(jsonPath("$.expectedAmount").value(200.00))
                .andExpect(jsonPath("$.actualAmount").value(199.00))
                .andExpect(jsonPath("$.transactionReference").value(mismatched))
                .andExpect(jsonPath("$.batchId").value(batchId));

        mockMvc.perform(get("/api/v1/reconciliation/exceptions/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());

        var stored = exceptions.findById(UUID.fromString(exceptionId)).orElseThrow();
        assertEquals(ExceptionStatus.RESOLVED, stored.getStatus());
        assertEquals(OPERATOR, stored.getResolvedBy());
        assertEquals(2L, stored.getVersion(),
                "the optimistic lock version must move on assignment and again on resolution");

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}", exceptionId)
                        .header("X-Operator-Id", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        assertEquals(1, list("batchId=" + batchId + "&status=RESOLVED").get("totalElements").asInt());
        assertEquals(1, list("batchId=" + batchId + "&status=OPEN").get("totalElements").asInt());

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}/assignment", exceptionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignedTo\":\"ops.bob\"}"))
                .andExpect(status().isConflict());

        String missingId = list("batchId=" + batchId + "&category=MISSING_INTERNAL")
                .get("items").get(0).get("id").asText();
        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}/ignore", missingId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"Known simulator record, no internal transaction expected\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IGNORED"))
                .andExpect(jsonPath("$.resolvedBy").value(OPERATOR))
                .andExpect(jsonPath("$.resolutionNotes").isNotEmpty());

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}/ignore", missingId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"Ignored again\"}"))
                .andExpect(status().isConflict());

        assertEquals(0, list("batchId=" + batchId + "&status=OPEN").get("totalElements").asInt());
        assertEquals(1, list("batchId=" + batchId + "&status=IGNORED").get("totalElements").asInt());
    }

    @Test
    void reopensAClosedExceptionAndAuditsTheTransition() throws Exception {
        String suffix = suffix();
        String batchId = upload("""
                ROW-1,TXN-REOPEN-%s,10.00,INR,SETTLED
                """.formatted(suffix), LocalDate.now(ZoneOffset.UTC)).get("id").asText();
        run(batchId);

        String exceptionId = list("batchId=" + batchId + "&status=OPEN&category=MISSING_INTERNAL")
                .get("items").get(0).get("id").asText();

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}", exceptionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"Closed by mistake\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));

        JsonNode reopened = reopen(exceptionId, "The gateway confirmed the transaction after all", 200);
        assertEquals("OPEN", reopened.get("status").asText());
        assertTrue(reopened.get("resolvedBy").isNull(), "reopening must clear the operator");
        assertTrue(reopened.get("resolvedAt").isNull(), "reopening must clear the resolution time");
        assertTrue(reopened.get("resolutionNotes").isNull(), "reopening must clear the resolution notes");

        var audits = reopenAudits.findByExceptionIdOrderByReopenedAtDesc(UUID.fromString(exceptionId));
        assertEquals(1, audits.size());
        assertEquals(ExceptionStatus.RESOLVED, audits.get(0).getPreviousStatus());
        assertEquals(OPERATOR, audits.get(0).getReopenedBy());
        assertEquals("The gateway confirmed the transaction after all", audits.get(0).getReason());

        assertEquals(1, list("batchId=" + batchId + "&status=OPEN&category=MISSING_INTERNAL")
                .get("totalElements").asInt());
        assertEquals(0, list("batchId=" + batchId + "&status=RESOLVED").get("totalElements").asInt());

        reopen(exceptionId, "Reopened twice", 409);

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}/ignore", exceptionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"Expected simulator record\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IGNORED"));

        assertEquals("OPEN", reopen(exceptionId, "The gateway sent a correction", 200).get("status").asText());
        var afterIgnore = reopenAudits.findByExceptionIdOrderByReopenedAtDesc(UUID.fromString(exceptionId));
        assertEquals(2, afterIgnore.size());
        assertEquals(ExceptionStatus.IGNORED, afterIgnore.get(0).getPreviousStatus());

        reopen(exceptionId, "   ", 400);
        reopen(UUID.randomUUID().toString(), "Nothing there", 404);
    }

    @Test
    void rejectsInvalidResolutionRequests() throws Exception {
        String suffix = suffix();
        LocalDate businessDate = LocalDate.now(ZoneOffset.UTC);
        String batchId = upload("""
                ROW-1,TXN-EXC-INVALID-%s,10.00,INR,SETTLED
                """.formatted(suffix), businessDate).get("id").asText();
        run(batchId);

        JsonNode open = list("batchId=" + batchId + "&status=OPEN&category=MISSING_INTERNAL&size=1");
        assertEquals(1, open.get("totalElements").asInt());
        String openException = open.get("items").get(0).get("id").asText();

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}", openException)
                        .header("X-Operator-Id", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("resolutionNotes"));

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}", UUID.randomUUID())
                        .header("X-Operator-Id", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"Nothing there\"}"))
                .andExpect(status().isNotFound());

        // none of the rejected requests may have closed the exception
        assertEquals(1, list("batchId=" + batchId + "&status=OPEN&category=MISSING_INTERNAL")
                .get("totalElements").asInt());
        assertTrue(exceptions.findById(UUID.fromString(openException)).orElseThrow().isOpen());

        // an unknown category is a valid free-text filter, it just matches nothing
        assertEquals(0, list("batchId=" + batchId + "&category=NOT_A_CATEGORY").get("totalElements").asInt());

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}/ignore", openException)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("resolutionNotes"));

        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}/assignment", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignedTo\":\"ops.alice\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void rejectsAnUnauthenticatedResolution() throws Exception {
        mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"Looked at it\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    private JsonNode reopen(String exceptionId, String reason, int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(patch("/api/v1/reconciliation/exceptions/{id}/reopen", exceptionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"%s\"}".formatted(reason)))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode list(String query) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/reconciliation/exceptions?" + query))
                .andExpect(status().isOk())
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode upload(String csv, LocalDate businessDate) throws Exception {
        return upload(utf8(csv), businessDate);
    }

    private JsonNode upload(MockMultipartFile file, LocalDate businessDate) throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/v1/settlements/upload")
                        .file(file)
                        .param("source", "GATEWAY_CSV")
                        .param("businessDate", businessDate.toString()))
                .andExpect(status().isCreated())
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void run(String batchId) throws Exception {
        mockMvc.perform(post("/api/v1/reconciliation/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"%s\"}".formatted(batchId)))
                .andExpect(status().isOk());
    }

    private static MockMultipartFile utf8(String csv) {
        return new MockMultipartFile("file", "settlement.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));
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
