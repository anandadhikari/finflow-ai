package com.finflow.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.payment.outbox.OutboxEventEntity;
import com.finflow.payment.outbox.OutboxEventRepository;
import com.finflow.payment.outbox.OutboxStatus;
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
 * The payment outbox has the same terminal guarantee as the transaction outbox: a row whose publish budget is
 * spent becomes {@code FAILED}, increments {@code finflow.outbox.failed}, and is not published late when the
 * broker returns.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.outbox.poll-interval-ms=200",
        "finflow.outbox.send-timeout-ms=500",
        "finflow.outbox.max-publish-attempts=2",
        "finflow.kafka.producer-max-block-ms=500",
        "finflow.payment.gateway.decline-percent=0",
        "finflow.payment.gateway.timeout-percent=0",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class PaymentOutboxTerminalFailureIntegrationTest {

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
    void marksAPaymentRowTerminalAfterItsPublishBudgetIsSpent() throws Exception {
        DockerClient docker = DockerClientFactory.instance().client();
        String brokerId = KAFKA.getContainerId();

        UUID paymentId;
        docker.pauseContainerCmd(brokerId).exec();
        try {
            paymentId = UUID.fromString(startPayment().get("id").asText());

            // Processing a payment commits two events (initiated, then succeeded by the simulated gateway);
            // the publisher spends the budget on the oldest pending row first.
            await("the outbox row becomes terminal FAILED", () -> {
                List<OutboxEventEntity> rows = outboxEvents.findByAggregateIdOrderByCreatedAtAsc(paymentId);
                return !rows.isEmpty() && rows.get(0).getStatus() == OutboxStatus.FAILED;
            });
        } finally {
            docker.unpauseContainerCmd(brokerId).exec();
        }

        OutboxEventEntity row = outboxEvents.findByAggregateIdOrderByCreatedAtAsc(paymentId).get(0);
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
                outboxEvents.findByAggregateIdOrderByCreatedAtAsc(paymentId).get(0).getStatus(),
                "a terminal row must not be published after the broker returns");
    }

    private JsonNode startPayment() throws Exception {
        String body = """
                {"transactionId":"%s","transactionRef":"TXN-%s","customerId":"%s","amount":640.25,"currency":"INR"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        MvcResult result = mockMvc.perform(post("/api/v1/payments/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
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
