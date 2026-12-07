package com.finflow.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.transaction.outbox.OutboxEventEntity;
import com.finflow.transaction.outbox.OutboxEventRepository;
import com.finflow.transaction.outbox.OutboxStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.github.dockerjava.api.DockerClient;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Kafka down at commit time" from the AGENTS.md failure matrix: the API must still accept the
 * transaction and record its event, and the publisher must deliver that event once the broker is back.
 *
 * <p>The broker container is paused rather than stopped: a paused broker keeps its port and its log but
 * answers nothing, which is what an outage looks like to the clients, and unpausing restores the same
 * broker (stopping would make Testcontainers recreate it on a different port).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.outbox.poll-interval-ms=200",
        "finflow.outbox.send-timeout-ms=1500",
        "finflow.kafka.producer-max-block-ms=1500",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class OutboxRecoveryIntegrationTest {

    private static final Duration FAILURE_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration RECOVERY_TIMEOUT = Duration.ofSeconds(120);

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
    private OutboxEventRepository outboxEvents;

    @Test
    void keepsTheEventWhenKafkaIsDownAndPublishesItAfterRecovery() throws Exception {
        DockerClient docker = DockerClientFactory.instance().client();
        String brokerId = KAFKA.getContainerId();

        UUID transactionId;
        docker.pauseContainerCmd(brokerId).exec();
        try {
            transactionId = UUID.fromString(createTransaction("777.00").get("id").asText());

            await("the event is recorded but not published", FAILURE_TIMEOUT, () -> {
                List<OutboxEventEntity> rows = outboxEvents.findByAggregateIdOrderByCreatedAtAsc(transactionId);
                return rows.size() == 1
                        && rows.get(0).getStatus() == OutboxStatus.PENDING
                        && rows.get(0).getAttempts() >= 1;
            });
        } finally {
            docker.unpauseContainerCmd(brokerId).exec();
        }

        await("the outbox event is published after the broker returns", RECOVERY_TIMEOUT, () -> outboxEvents
                .findByAggregateIdOrderByCreatedAtAsc(transactionId).stream()
                .anyMatch(row -> EventTypes.TRANSACTION_CREATED.equals(row.getEventType())
                        && row.getStatus() == OutboxStatus.PUBLISHED));

        List<OutboxEventEntity> rows = outboxEvents.findByAggregateIdOrderByCreatedAtAsc(transactionId);
        assertEquals(1, rows.size(), "recovery must not duplicate the event row");
        assertTrue(rows.get(0).getPublishedAt() != null, "published_at must be recorded");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/transactions/{id}/events", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventType").value(EventTypes.TRANSACTION_CREATED))
                .andExpect(jsonPath("$[0].publishedAt").isNotEmpty());
    }

    private JsonNode createTransaction(String amount) throws Exception {
        String body = """
                {"customerId":"%s","amount":%s,"currency":"INR","paymentMethod":"UPI"}
                """.formatted(UUID.randomUUID(), amount);
        MvcResult result = mockMvc.perform(post("/api/v1/transactions")
                        .header("Idempotency-Key", "recovery-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static void await(String description, Duration timeout, BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            try {
                if (condition.getAsBoolean()) {
                    return;
                }
            } catch (RuntimeException ignored) {
                // The table is unreachable for a moment around the broker restart; keep polling.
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
