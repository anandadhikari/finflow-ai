package com.finflow.transaction.outbox;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.TraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Publishes one locked batch of outbox rows.
 *
 * <p>Rows are locked with {@code FOR UPDATE SKIP LOCKED} for the duration of the batch, so concurrent
 * publisher instances never claim the same row. A failed publish leaves the row {@code PENDING} with an
 * incremented attempt counter; the next poll retries it, which is how the system survives Kafka being
 * unavailable while a transaction still commits.
 */
@Component
public class OutboxBatchPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxBatchPublisher.class);

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final Clock clock;
    private final int batchSize;
    private final long sendTimeoutMs;

    public OutboxBatchPublisher(OutboxEventRepository repository,
                                KafkaTemplate<String, String> kafkaTemplate,
                                Clock clock,
                                @Value("${finflow.outbox.batch-size:50}") int batchSize,
                                @Value("${finflow.outbox.send-timeout-ms:5000}") long sendTimeoutMs) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.clock = clock;
        this.batchSize = batchSize;
        this.sendTimeoutMs = sendTimeoutMs;
    }

    @Transactional
    public void publishBatch() {
        List<OutboxEventEntity> pending = repository.lockPending(batchSize);
        if (pending.isEmpty()) {
            return;
        }

        for (OutboxEventEntity row : pending) {
            try {
                String json = DomainEventMapper.write(envelope(row));
                kafkaTemplate.send(row.getTopic(), row.getPartitionKey(), json)
                        .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                row.markPublished(Instant.now(clock));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                row.markFailed("publish interrupted");
                return;
            } catch (Exception failure) {
                row.markFailed(failure.getMessage());
                log.warn("Outbox event {} ({}) stays PENDING after a failed publish: {}",
                        row.getId(), row.getEventType(), failure.toString());
                // Kafka is most likely down; stop this batch instead of hammering every remaining row.
                return;
            }
        }
    }

    private static DomainEvent envelope(OutboxEventEntity row) {
        return new DomainEvent(
                row.getId(),
                row.getEventType(),
                row.getAggregateId(),
                row.getCreatedAt(),
                new TraceContext(row.getTraceId(), row.getSpanId()),
                row.getPayload());
    }
}
