package com.finflow.reconciliation.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.TraceContext;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An event committed atomically with the reconciliation change that produced it. The row id doubles as the Kafka
 * event id, so a retried publish keeps the same identity and consumers can still dedupe.
 */
@Entity
@Table(name = "outbox_events")
public class OutboxEventEntity {

    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    private UUID id;

    @Column(name = "topic", nullable = false, length = 100)
    private String topic;

    @Column(name = "partition_key", nullable = false, length = 100)
    private String partitionKey;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private JsonNode payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OutboxStatus status;

    @Column(name = "trace_id", nullable = false, length = 32)
    private String traceId;

    @Column(name = "span_id", nullable = false, length = 16)
    private String spanId;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    /** Required by JPA. */
    protected OutboxEventEntity() {
    }

    public OutboxEventEntity(UUID id,
                             String topic,
                             String partitionKey,
                             UUID aggregateId,
                             String eventType,
                             JsonNode payload,
                             TraceContext trace,
                             Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.topic = Objects.requireNonNull(topic, "topic");
        this.partitionKey = Objects.requireNonNull(partitionKey, "partitionKey");
        this.aggregateId = Objects.requireNonNull(aggregateId, "aggregateId");
        this.eventType = Objects.requireNonNull(eventType, "eventType");
        this.payload = Objects.requireNonNull(payload, "payload");
        this.status = OutboxStatus.PENDING;
        this.traceId = Objects.requireNonNull(trace, "trace").traceId();
        this.spanId = trace.spanId();
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public void markPublished(Instant now) {
        this.status = OutboxStatus.PUBLISHED;
        this.publishedAt = Objects.requireNonNull(now, "now");
        this.lastError = null;
    }

    /**
     * Records a failed publish. Until the attempt budget is spent the row stays {@code PENDING} and is retried;
     * the attempt that reaches the budget makes the row terminal {@code FAILED}.
     *
     * @return true when this attempt made the row terminal
     */
    public boolean markFailed(String reason, int maxAttempts) {
        this.attempts++;
        this.lastError = reason == null
                ? null
                : reason.substring(0, Math.min(reason.length(), MAX_ERROR_LENGTH));
        if (attempts >= Math.max(1, maxAttempts)) {
            this.status = OutboxStatus.FAILED;
            return true;
        }
        return false;
    }

    /** Makes a terminal {@code FAILED} row publishable again, restarting its attempt budget. */
    public void requeue() {
        if (status != OutboxStatus.FAILED) {
            throw new IllegalStateException("Only a FAILED outbox event can be requeued");
        }
        this.status = OutboxStatus.PENDING;
        this.attempts = 0;
        this.lastError = null;
    }

    /** Rebuilds the envelope that was committed with the reconciliation change. */
    public DomainEvent toDomainEvent() {
        return new DomainEvent(id, eventType, aggregateId, createdAt,
                new TraceContext(traceId, spanId), payload);
    }

    public UUID getId() {
        return id;
    }

    public String getTopic() {
        return topic;
    }

    public String getPartitionKey() {
        return partitionKey;
    }

    public UUID getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public JsonNode getPayload() {
        return payload;
    }

    public OutboxStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public String getTraceId() {
        return traceId;
    }

    public String getSpanId() {
        return spanId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
