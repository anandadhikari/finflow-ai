package com.finflow.notification;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.ReconciliationExceptionOpenedPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.notification.delivery.NotificationSender;
import com.finflow.notification.entity.NotificationEntity;
import com.finflow.notification.outbox.OutboxEventRepository;
import com.finflow.notification.outbox.OutboxStatus;
import com.finflow.notification.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Consumes {@code reconciliation-events} against PostgreSQL 16 + Kafka: one notification per event even when the
 * event is delivered twice, the delivery is recorded, and the read API exposes it.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        "finflow.notification.retry-interval-ms=500"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
@Import(NotificationDeliveryIntegrationTest.RecordingSenderConfiguration.class)
class NotificationDeliveryIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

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
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private NotificationRepository notifications;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Autowired
    private RecordingSender sender;

    @Test
    void createsOneSentNotificationPerEventAndServesIt() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        DomainEvent event = exceptionOpened(exceptionId, "TXN-NOTIFY-1");

        send(event);
        send(event);

        await("the notification is sent", () -> notifications.findByEventId(event.eventId())
                .map(notification -> notification.getStatus().name().equals("SENT"))
                .orElse(false));

        NotificationEntity notification = notifications.findByEventId(event.eventId()).orElseThrow();
        assertEquals(exceptionId, notification.getExceptionId());
        assertEquals("TXN-NOTIFY-1", notification.getTransactionReference());
        assertNotNull(notification.getSentAt());
        assertEquals(1, notifications.findAll().stream()
                .filter(row -> row.getEventId().equals(event.eventId()))
                .count(), "a redelivered event must not create a second notification");
        assertTrue(sender.delivered(exceptionId));
        await("the delivery receipt is published", () -> outboxEvents.findAll().stream()
                .anyMatch(row -> row.getAggregateId().equals(notification.getId())
                        && row.getStatus() == OutboxStatus.PUBLISHED
                        && EventTypes.NOTIFICATION_SENT.equals(row.getEventType())));

        mockMvc.perform(get("/api/v1/notifications/{id}", notification.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SENT"))
                .andExpect(jsonPath("$.transactionReference").value("TXN-NOTIFY-1"))
                .andExpect(jsonPath("$.attempts").value(0));

        mockMvc.perform(get("/api/v1/notifications").param("status", "SENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(notification.getId().toString()));
    }

    @Test
    void ignoresEventTypesItDoesNotHandle() throws Exception {
        DomainEvent other = new DomainEvent(
                UUID.randomUUID(), EventTypes.TRANSACTION_CREATED, UUID.randomUUID(), Instant.now(),
                TraceContext.random(), DomainEventMapper.toPayload(
                        java.util.Map.of("transactionId", UUID.randomUUID().toString())));

        send(other);
        Thread.sleep(1_500);
        assertFalse(notifications.findByEventId(other.eventId()).isPresent());
    }

    private DomainEvent exceptionOpened(UUID exceptionId, String reference) {
        return new DomainEvent(
                UUID.randomUUID(),
                EventTypes.RECONCILIATION_EXCEPTION_OPENED,
                exceptionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new ReconciliationExceptionOpenedPayload(
                        exceptionId,
                        UUID.randomUUID(),
                        "BATCH-TEST",
                        UUID.randomUUID(),
                        reference,
                        "AMOUNT_MISMATCH",
                        "HIGH",
                        new BigDecimal("200.00"),
                        new BigDecimal("199.00"))));
    }

    private void send(DomainEvent event) throws Exception {
        kafkaTemplate.send(KafkaTopics.RECONCILIATION_EVENTS, event.aggregateId().toString(),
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

    /** Replaces the simulated sender so the test can assert what would have been delivered. */
    @TestConfiguration
    static class RecordingSenderConfiguration {

        @Bean
        @Primary
        RecordingSender recordingSender() {
            return new RecordingSender();
        }
    }

    static class RecordingSender implements NotificationSender {

        private final List<UUID> delivered = new CopyOnWriteArrayList<>();

        @Override
        public void send(NotificationEntity notification) {
            delivered.add(notification.getExceptionId());
        }

        boolean delivered(UUID exceptionId) {
            return delivered.contains(exceptionId);
        }
    }
}
