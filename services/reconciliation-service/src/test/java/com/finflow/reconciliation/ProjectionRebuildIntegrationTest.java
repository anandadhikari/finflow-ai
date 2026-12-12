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
import com.finflow.reconciliation.entity.ProjectionRebuildAuditEntity;
import com.finflow.reconciliation.entity.ProjectionRebuildStatus;
import com.finflow.reconciliation.repository.InternalTransactionRepository;
import com.finflow.reconciliation.repository.ProjectionRebuildAuditRepository;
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
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The projection rebuild is ADMIN-only, audited with the caller and outcome, and converges: a second rebuild of
 * the same topic leaves the same projection behind.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.admin", roles = "ADMIN")
class ProjectionRebuildIntegrationTest {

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
    private ProjectionRebuildAuditRepository audits;

    @Test
    void rebuildsFromTheTopicAuditsTheRunAndConverges() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String reference = "TXN-REBUILD-" + suffix;
        UUID transactionId = UUID.randomUUID();

        send(transactionCreated(transactionId, reference, "150.00"));
        sendStatusChange(transactionId, reference, "SUCCESS");
        await("the projection sees the settled transaction", () -> internalTransactions
                .findByTransactionRef(reference)
                .map(transaction -> "SUCCESS".equals(transaction.getStatus()))
                .orElse(false));

        JsonNode first = rebuild();
        assertNotNull(first.get("rebuildId"));
        assertTrue(first.get("eventsApplied").asInt() >= 2,
                "both the created and the status-changed event must be replayed");
        assertEquals(0, first.get("failedEvents").asInt());
        assertEquals("COMPLETED", first.get("status").asText());

        assertTrue(internalTransactions.findByTransactionRef(reference).isPresent(),
                "the projection must be rebuilt, not left empty");
        ProjectionRebuildAuditEntity audit = audits.findAllByOrderByStartedAtDesc().get(0);
        assertEquals(UUID.fromString(first.get("rebuildId").asText()), audit.getId());
        assertEquals("ops.admin", audit.getRequestedBy());
        assertEquals(ProjectionRebuildStatus.COMPLETED, audit.getStatus());
        assertEquals(first.get("eventsApplied").asLong(), audit.getEventsApplied());
        assertNotNull(audit.getCompletedAt());

        JsonNode second = rebuild();
        assertEquals("COMPLETED", second.get("status").asText());
        assertEquals(2, audits.count(), "every rebuild is audited");
        assertEquals(1, internalTransactions.findAll().stream()
                .filter(transaction -> reference.equals(transaction.getTransactionRef()))
                .count(), "replaying the same topic must not duplicate the projection row");
    }

    @Test
    @WithMockUser(username = "ops.operator", roles = "OPERATOR")
    void rejectsACallerWithoutTheAdminRole() throws Exception {
        long auditsBefore = audits.count();

        mockMvc.perform(post("/api/v1/admin/projection/rebuild"))
                .andExpect(status().isForbidden());

        assertEquals(auditsBefore, audits.count(), "a rejected call must not start a rebuild");
    }

    private JsonNode rebuild() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/admin/projection/rebuild"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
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
