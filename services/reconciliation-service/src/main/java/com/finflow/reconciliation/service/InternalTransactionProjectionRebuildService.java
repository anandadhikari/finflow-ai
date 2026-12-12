package com.finflow.reconciliation.service;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.KafkaTopics;
import com.finflow.reconciliation.entity.ProjectionRebuildAuditEntity;
import com.finflow.reconciliation.entity.ProjectionRebuildStatus;
import com.finflow.reconciliation.event.ProcessedEventRepository;
import com.finflow.reconciliation.repository.InternalTransactionRepository;
import com.finflow.reconciliation.repository.ProjectionRebuildAuditRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/**
 * Rebuilds the {@code internal_transactions} projection from the retained {@code transaction-events} topic.
 *
 * <p>A consumer with a fresh group id reads from the beginning, so the rebuild does not depend on the
 * main consumer's committed offsets. The projection and dedupe tables are cleared in one transaction, then
 * every event is re-applied idempotently: replaying the same topic twice converges on the same projection.
 *
 * <p>Every attempt is audited in {@code projection_rebuild_audit}. The {@code STARTED} row is written before
 * the clear, so an interrupted rebuild remains visible and is not mistaken for a clean one.
 */
@Service
public class InternalTransactionProjectionRebuildService {

    private static final Logger log = LoggerFactory.getLogger(InternalTransactionProjectionRebuildService.class);
    private static final Duration POLL_TIMEOUT = Duration.ofMillis(500);
    private static final Duration IDLE_LIMIT = Duration.ofSeconds(2);

    private final InternalTransactionProjector projector;
    private final InternalTransactionRepository internalTransactions;
    private final ProcessedEventRepository processedEvents;
    private final ProjectionRebuildAuditRepository audits;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final String bootstrapServers;

    public InternalTransactionProjectionRebuildService(InternalTransactionProjector projector,
                                                      InternalTransactionRepository internalTransactions,
                                                      ProcessedEventRepository processedEvents,
                                                      ProjectionRebuildAuditRepository audits,
                                                      TransactionTemplate transactionTemplate,
                                                      Clock clock,
                                                      @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        this.projector = projector;
        this.internalTransactions = internalTransactions;
        this.processedEvents = processedEvents;
        this.audits = audits;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.bootstrapServers = bootstrapServers;
    }

    public RebuildResult rebuild(String requestedBy) {
        UUID rebuildId = UUID.randomUUID();
        ProjectionRebuildAuditEntity audit =
                audits.save(new ProjectionRebuildAuditEntity(rebuildId, requestedBy, Instant.now(clock)));

        long applied = 0;
        long failed = 0;
        try {
            clearProjection();

            Properties properties = new Properties();
            properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
            properties.put(ConsumerConfig.GROUP_ID_CONFIG, "reconciliation-rebuild-" + UUID.randomUUID());
            properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
            properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
            properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
            properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");

            long idleSince = System.currentTimeMillis();
            try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
                consumer.subscribe(List.of(KafkaTopics.TRANSACTION_EVENTS));
                consumer.poll(POLL_TIMEOUT); // trigger partition assignment
                consumer.seekToBeginning(consumer.assignment());

                while (System.currentTimeMillis() - idleSince < IDLE_LIMIT.toMillis()) {
                    ConsumerRecords<String, String> records = consumer.poll(POLL_TIMEOUT);
                    if (records.isEmpty()) {
                        continue;
                    }
                    idleSince = System.currentTimeMillis();
                    List<DomainEvent> events = new ArrayList<>();
                    for (ConsumerRecord<String, String> record : records) {
                        try {
                            events.add(DomainEventMapper.read(record.value()));
                        } catch (Exception exception) {
                            failed++;
                            log.warn("Skipping unreadable transaction event during rebuild: {}",
                                    exception.getMessage());
                        }
                    }
                    for (DomainEvent event : events) {
                        try {
                            projector.apply(event);
                            applied++;
                        } catch (Exception exception) {
                            failed++;
                            log.warn("Failed to apply {} during rebuild: {}",
                                    event.eventId(), exception.getMessage());
                        }
                    }
                    consumer.commitSync();
                }
            }

            audit.complete(applied, failed, Instant.now(clock));
            audits.save(audit);
            log.info("Rebuild {} requested by {} applied {} event(s), {} failed",
                    rebuildId, requestedBy, applied, failed);
            return new RebuildResult(rebuildId, applied, failed, audit.getStatus());
        } catch (RuntimeException failure) {
            audit.fail(failure.getMessage(), Instant.now(clock));
            audits.save(audit);
            log.error("Rebuild {} requested by {} failed after {} event(s)", rebuildId, requestedBy, applied,
                    failure);
            throw failure;
        }
    }

    private void clearProjection() {
        transactionTemplate.executeWithoutResult(status -> {
            internalTransactions.deleteAllInBatch();
            processedEvents.deleteAllInBatch();
        });
    }

    /**
     * @param eventsApplied events re-applied to the projection
     * @param failedEvents  events that could not be read or applied; a non-zero value makes the audit FAILED
     */
    public record RebuildResult(UUID rebuildId, long eventsApplied, long failedEvents,
                                ProjectionRebuildStatus status) {
    }
}
