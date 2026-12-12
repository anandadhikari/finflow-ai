package com.finflow.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One audited rebuild attempt. The row is written before the projection is cleared, so an interrupted or
 * failed rebuild is still visible as {@code STARTED}/{@code FAILED} instead of disappearing.
 */
@Entity
@Table(name = "projection_rebuild_audit")
public class ProjectionRebuildAuditEntity {

    @Id
    private UUID id;

    @Column(name = "requested_by", nullable = false, length = 100)
    private String requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ProjectionRebuildStatus status;

    @Column(name = "events_applied", nullable = false)
    private long eventsApplied;

    @Column(name = "failed_events", nullable = false)
    private long failedEvents;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected ProjectionRebuildAuditEntity() {
        // For JPA.
    }

    public ProjectionRebuildAuditEntity(UUID id, String requestedBy, Instant startedAt) {
        this.id = id;
        this.requestedBy = requestedBy;
        this.status = ProjectionRebuildStatus.STARTED;
        this.startedAt = startedAt;
    }

    public void complete(long eventsApplied, long failedEvents, Instant completedAt) {
        this.status = failedEvents == 0 ? ProjectionRebuildStatus.COMPLETED : ProjectionRebuildStatus.FAILED;
        this.eventsApplied = eventsApplied;
        this.failedEvents = failedEvents;
        this.completedAt = completedAt;
        if (failedEvents > 0) {
            this.errorMessage = failedEvents + " event(s) could not be applied";
        }
    }

    public void fail(String message, Instant completedAt) {
        this.status = ProjectionRebuildStatus.FAILED;
        this.completedAt = completedAt;
        this.errorMessage = message == null ? null : message.substring(0, Math.min(message.length(), 500));
    }

    public UUID getId() {
        return id;
    }

    public String getRequestedBy() {
        return requestedBy;
    }

    public ProjectionRebuildStatus getStatus() {
        return status;
    }

    public long getEventsApplied() {
        return eventsApplied;
    }

    public long getFailedEvents() {
        return failedEvents;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
