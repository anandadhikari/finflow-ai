package com.finflow.notification;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.ReconciliationExceptionOpenedPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.notification.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Recovers from a broker that is down while a consumer is starting.
 *
 * <p>Listeners do not auto-start. The test publishes an event while the broker is up, pauses the broker, starts the
 * listeners (they cannot connect), confirms that nothing was processed, resumes the broker and expects the event to
 * be processed exactly once. This is the consumer-side counterpart of the transaction service's outbox recovery
 * test: the event survives the outage, the consumer reconnects on its own, and no duplicate effect is created.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.consumer.properties.retry.backoff.ms=200",
        "spring.kafka.consumer.properties.reconnect.backoff.max.ms=1000"
})
class BrokerDropRecoveryIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(60);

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
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    private NotificationRepository notifications;

    @Test
    void processesTheEventOnceAfterTheBrokerReturns() throws Exception {
        DomainEvent event = exceptionOpened("TXN-BROKER-DROP-1");
        kafkaTemplate.send(KafkaTopics.RECONCILIATION_EVENTS, event.aggregateId().toString(),
                DomainEventMapper.write(event)).get(10, TimeUnit.SECONDS);

        pauseBroker();
        try {
            listenerRegistry.start();
            // The consumer cannot connect while the broker is paused, so nothing may be processed yet.
            Thread.sleep(4_000);
            assertFalse(notifications.findByEventId(event.eventId()).isPresent(),
                    "no event may be consumed while the broker is paused");
        } finally {
            unpauseBroker();
        }

        await("the notification is created after the broker returns",
                () -> notifications.findByEventId(event.eventId()).isPresent());
        await("the notification is sent after the broker returns",
                () -> notifications.findByEventId(event.eventId())
                        .map(row -> "SENT".equals(row.getStatus().name()))
                        .orElse(false));

        assertEquals(1, notifications.findAll().stream()
                        .filter(row -> row.getEventId().equals(event.eventId()))
                        .count(),
                "the event must be processed exactly once after the broker returns");
    }

    /** The Kafka container type has no pause helper, so the Docker client is used; the port stays the same. */
    private static void pauseBroker() {
        KAFKA.getDockerClient().pauseContainerCmd(KAFKA.getContainerId()).exec();
    }

    private static void unpauseBroker() {
        KAFKA.getDockerClient().unpauseContainerCmd(KAFKA.getContainerId()).exec();
    }

    private DomainEvent exceptionOpened(String reference) {
        UUID exceptionId = UUID.randomUUID();
        return new DomainEvent(
                UUID.randomUUID(),
                EventTypes.RECONCILIATION_EXCEPTION_OPENED,
                exceptionId,
                Instant.now(),
                TraceContext.random(),
                DomainEventMapper.toPayload(new ReconciliationExceptionOpenedPayload(
                        exceptionId,
                        UUID.randomUUID(),
                        "BATCH-BROKER-DROP",
                        UUID.randomUUID(),
                        reference,
                        "AMOUNT_MISMATCH",
                        "HIGH",
                        new BigDecimal("200.00"),
                        new BigDecimal("199.00"))));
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
