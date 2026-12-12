package com.finflow.notification.outbox;

import com.finflow.common.events.DomainEventMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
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

/** Publishes one locked batch of notification receipt events. */
@Component
public class OutboxBatchPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxBatchPublisher.class);

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final Clock clock;
    private final int batchSize;
    private final long sendTimeoutMs;
    private final int maxPublishAttempts;
    private final Counter failedRows;

    public OutboxBatchPublisher(OutboxEventRepository repository,
                                KafkaTemplate<String, String> kafkaTemplate,
                                Clock clock,
                                MeterRegistry meterRegistry,
                                @Value("${finflow.outbox.batch-size:50}") int batchSize,
                                @Value("${finflow.outbox.send-timeout-ms:5000}") long sendTimeoutMs,
                                @Value("${finflow.outbox.max-publish-attempts:100}") int maxPublishAttempts) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.clock = clock;
        this.batchSize = batchSize;
        this.sendTimeoutMs = sendTimeoutMs;
        this.maxPublishAttempts = Math.max(1, maxPublishAttempts);
        this.failedRows = Counter.builder("finflow.outbox.failed")
                .description("Outbox rows that exhausted their publish attempts and became terminal")
                .register(meterRegistry);
    }

    @Transactional
    public void publishBatch() {
        List<OutboxEventEntity> pending = repository.lockPending(batchSize);
        for (OutboxEventEntity row : pending) {
            try {
                kafkaTemplate.send(row.getTopic(), row.getPartitionKey(),
                                DomainEventMapper.write(row.toDomainEvent()))
                        .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                row.markPublished(Instant.now(clock));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                recordFailure(row, "publish interrupted", interrupted);
                return;
            } catch (Exception failure) {
                recordFailure(row, failure.getMessage(), failure);
                return;
            }
        }
    }

    private void recordFailure(OutboxEventEntity row, String reason, Exception failure) {
        if (row.markFailed(reason, maxPublishAttempts)) {
            failedRows.increment();
            log.error("Notification receipt {} exhausted {} publish attempts and is now FAILED: {}",
                    row.getId(), maxPublishAttempts, failure.toString());
        } else {
            log.warn("Notification receipt {} stays PENDING after attempt {}/{}: {}",
                    row.getId(), row.getAttempts(), maxPublishAttempts, failure.toString());
        }
    }
}
