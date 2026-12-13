package com.finflow.payment.outbox;

import com.finflow.common.events.DomainEventMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Publishes one locked batch of outbox rows. A failed publish increments the attempt counter and leaves the row
 * {@code PENDING}, so a payment that succeeded while Kafka was down is still reported once Kafka returns.
 *
 * <p>The retries are bounded: the attempt that reaches {@code finflow.outbox.max-publish-attempts} moves the row
 * to the terminal {@code FAILED} state, increments {@code finflow.outbox.failed} and is logged at ERROR. A
 * terminal row stops being polled instead of staying {@code PENDING} forever without anyone noticing.
 */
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
    private final Tracer tracer;

    public OutboxBatchPublisher(OutboxEventRepository repository,
                                KafkaTemplate<String, String> kafkaTemplate,
                                Clock clock,
                                MeterRegistry meterRegistry,
                                ObjectProvider<Tracer> tracers,
                                @Value("${finflow.outbox.batch-size:50}") int batchSize,
                                @Value("${finflow.outbox.send-timeout-ms:5000}") long sendTimeoutMs,
                                @Value("${finflow.outbox.max-publish-attempts:100}") int maxPublishAttempts) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.clock = clock;
        this.batchSize = batchSize;
        this.sendTimeoutMs = sendTimeoutMs;
        this.maxPublishAttempts = Math.max(1, maxPublishAttempts);
        this.tracer = tracers.getIfAvailable(() -> Tracer.NOOP);
        this.failedRows = Counter.builder("finflow.outbox.failed")
                .description("Outbox rows that exhausted their publish attempts and became terminal")
                .register(meterRegistry);
    }

    @Transactional
    public void publishBatch() {
        List<OutboxEventEntity> pending = repository.lockPending(batchSize);
        if (pending.isEmpty()) {
            return;
        }

        for (OutboxEventEntity row : pending) {
            try {
                String json = DomainEventMapper.write(row.toDomainEvent());
                Span span = tracer.spanBuilder()
                        .setParent(tracer.traceContextBuilder()
                                .traceId(row.getTraceId())
                                .spanId(row.getSpanId())
                                .sampled(true)
                                .build())
                        .name("outbox.publish " + row.getEventType())
                        .start();
                try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
                    kafkaTemplate.send(row.getTopic(), row.getPartitionKey(), json)
                            .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                } finally {
                    span.end();
                }
                row.markPublished(Instant.now(clock));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                recordFailure(row, "publish interrupted", interrupted);
                return;
            } catch (Exception failure) {
                recordFailure(row, failure.getMessage(), failure);
                // Kafka is most likely down; stop this batch instead of hammering every remaining row.
                return;
            }
        }
    }

    private void recordFailure(OutboxEventEntity row, String reason, Exception failure) {
        if (row.markFailed(reason, maxPublishAttempts)) {
            failedRows.increment();
            log.error("Outbox event {} ({}, aggregate {}) exhausted {} publish attempts and is now FAILED: {}",
                    row.getId(), row.getEventType(), row.getAggregateId(), maxPublishAttempts,
                    failure.toString());
        } else {
            log.warn("Outbox event {} ({}) stays PENDING after attempt {}/{}: {}",
                    row.getId(), row.getEventType(), row.getAttempts(), maxPublishAttempts,
                    failure.toString());
        }
    }
}
