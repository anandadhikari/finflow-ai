package com.finflow.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One reopening of a closed exception. The exception row itself only says "OPEN" after the action, so this row
 * is the record of which terminal state it came from, why, and who reopened it.
 */
@Entity
@Table(name = "reconciliation_exception_reopen_audit")
public class ExceptionReopenAuditEntity {

    @Id
    private UUID id;

    @Column(name = "exception_id", nullable = false)
    private UUID exceptionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status", nullable = false, length = 20)
    private ExceptionStatus previousStatus;

    @Column(name = "reason", nullable = false, length = 1000)
    private String reason;

    @Column(name = "reopened_by", nullable = false, length = 100)
    private String reopenedBy;

    @Column(name = "reopened_at", nullable = false)
    private Instant reopenedAt;

    /** Required by JPA. */
    protected ExceptionReopenAuditEntity() {
    }

    public ExceptionReopenAuditEntity(UUID id,
                                      UUID exceptionId,
                                      ExceptionStatus previousStatus,
                                      String reason,
                                      String reopenedBy,
                                      Instant reopenedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.exceptionId = Objects.requireNonNull(exceptionId, "exceptionId");
        this.previousStatus = Objects.requireNonNull(previousStatus, "previousStatus");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.reopenedBy = Objects.requireNonNull(reopenedBy, "reopenedBy");
        this.reopenedAt = Objects.requireNonNull(reopenedAt, "reopenedAt");
    }

    public UUID getId() {
        return id;
    }

    public UUID getExceptionId() {
        return exceptionId;
    }

    public ExceptionStatus getPreviousStatus() {
        return previousStatus;
    }

    public String getReason() {
        return reason;
    }

    public String getReopenedBy() {
        return reopenedBy;
    }

    public Instant getReopenedAt() {
        return reopenedAt;
    }
}
