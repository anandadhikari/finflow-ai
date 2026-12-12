package com.finflow.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.transaction.outbox.OutboxEventEntity;
import com.finflow.transaction.outbox.OutboxEventRepository;
import com.finflow.transaction.outbox.OutboxStatus;
import com.github.dockerjava.api.DockerClient;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * An outbox row that cannot be published must not stay {@code PENDING} forever silently. With a budget of two
 * attempts and the broker paused, the row becomes terminal {@code FAILED}, increments
 * {@code finflow.outbox.failed}, and stays terminal after the broker returns (no late publish).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.outbox.poll-interval-ms=200",
        "finflow.outbox.send-timeout-ms=500",
        "finflow.outbox.max-publish-attempts=2",
        "finflow.kafka.producer-max-block-ms=500",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class OutboxTerminalFailureIntegrationTest {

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
    private OutboxEventRepository outboxEvents;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void marksARowTerminalAfterItsPublishBudgetIsSpent() throws Exception {
        DockerClient docker = DockerClientFactory.instance().client();
        String brokerId = KAFKA.getContainerId();

        UUID transactionId;
        docker.pauseContainerCmd(brokerId).exec();
        try {
            transactionId = UUID.fromString(createTransaction().get("id").asText());

            await("the outbox row becomes terminal FAILED", () -> {
                List<OutboxEventEntity> rows =
                        outboxEvents.findByAggregateIdOrderByCreatedAtAsc(transactionId);
                return rows.size() == 1 && rows.get(0).getStatus() == OutboxStatus.FAILED;
            });
        } finally {
            docker.unpauseContainerCmd(brokerId).exec();
        }

        OutboxEventEntity row = outboxEvents.findByAggregateIdOrderByCreatedAtAsc(transactionId).get(0);
        assertEquals(OutboxStatus.FAILED, row.getStatus());
        assertTrue(row.getAttempts() >= 2, "the budget must be spent before the row is terminal");
        assertNotNull(row.getLastError());
        assertEquals(null, row.getPublishedAt());

        double failedRows = meterRegistry.find("finflow.outbox.failed").counters().stream()
                .mapToDouble(Counter::count)
                .sum();
        assertTrue(failedRows >= 1, "the terminal row must be observable through finflow.outbox.failed");

        Thread.sleep(1_500);
        assertEquals(OutboxStatus.FAILED,
                outboxEvents.findByAggregateIdOrderByCreatedAtAsc(transactionId).get(0).getStatus(),
                "a terminal row must not be published after the broker returns");
    }

    private JsonNode createTransaction() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/transactions")
                        .header("Idempotency-Key", "terminal-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"%s","amount":500.00,"currency":"INR","paymentMethod":"UPI"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static void await(String description, BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            try {
                if (condition.getAsBoolean()) {
                    return;
                }
            } catch (RuntimeException ignored) {
                // The publisher may be mid-transaction; keep polling.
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
