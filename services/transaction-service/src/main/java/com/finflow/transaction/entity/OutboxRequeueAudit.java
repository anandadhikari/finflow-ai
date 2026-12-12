package com.finflow.transaction.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One manual outbox requeue attempt: who did it, for which event, and whether the row was eligible. */
@Entity
@Table(name = "outbox_requeue_audit")
public class OutboxRequeueAudit {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "detail", length = 500)
    private String detail;

    @Column(name = "requeued_by", nullable = false, length = 100)
    private String requeuedBy;

    @Column(name = "requeued_at", nullable = false)
    private Instant requeuedAt;

    protected OutboxRequeueAudit() {
        // For JPA.
    }

    public OutboxRequeueAudit(UUID id,
                              UUID eventId,
                              String status,
                              String detail,
                              String requeuedBy,
                              Instant requeuedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.eventId = Objects.requireNonNull(eventId, "eventId");
        this.status = Objects.requireNonNull(status, "status");
        this.detail = detail;
        this.requeuedBy = Objects.requireNonNull(requeuedBy, "requeuedBy");
        this.requeuedAt = Objects.requireNonNull(requeuedAt, "requeuedAt");
    }

    public String getStatus() {
        return status;
    }

    public String getRequeuedBy() {
        return requeuedBy;
    }
}
