package com.finflow.transaction.event;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Record that this consumer group already applied an event. Written in the same transaction as the
 * business change it guards, so a redelivered event either sees the marker or re-applies nothing.
 */
@Entity
@Table(name = "processed_events")
public class ProcessedEventEntity {

    @Id
    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "consumer_group", nullable = false, length = 100)
    private String consumerGroup;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /** Required by JPA. */
    protected ProcessedEventEntity() {
    }

    public ProcessedEventEntity(UUID eventId, String consumerGroup, String eventType, Instant processedAt) {
        this.eventId = Objects.requireNonNull(eventId, "eventId");
        this.consumerGroup = Objects.requireNonNull(consumerGroup, "consumerGroup");
        this.eventType = Objects.requireNonNull(eventType, "eventType");
        this.processedAt = Objects.requireNonNull(processedAt, "processedAt");
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getConsumerGroup() {
        return consumerGroup;
    }

    public String getEventType() {
        return eventType;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
