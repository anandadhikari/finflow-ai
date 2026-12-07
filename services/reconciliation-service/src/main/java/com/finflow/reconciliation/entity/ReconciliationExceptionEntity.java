package com.finflow.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import com.finflow.reconciliation.exception.ExceptionAlreadyResolvedException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Work item created for every non-matching result. One exception per result, enforced by a unique
 * constraint, so re-running a batch cannot raise the same exception twice.
 */
@Entity
@Table(name = "reconciliation_exceptions")
public class ReconciliationExceptionEntity {

    @Id
    private UUID id;

    @Column(name = "reconciliation_result_id", nullable = false, unique = true)
    private UUID reconciliationResultId;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private ExceptionSeverity severity;

    @Column(name = "category", nullable = false, length = 40)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ExceptionStatus status;

    @Column(name = "assigned_to", length = 100)
    private String assignedTo;

    @Column(name = "resolution_notes", length = 1000)
    private String resolutionNotes;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolved_by", length = 100)
    private String resolvedBy;

    /** Guards two operators resolving the same exception at once. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Required by JPA. */
    protected ReconciliationExceptionEntity() {
    }

    public ReconciliationExceptionEntity(UUID id,
                                         UUID reconciliationResultId,
                                         ExceptionSeverity severity,
                                         String category,
                                         Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.reconciliationResultId = Objects.requireNonNull(reconciliationResultId, "reconciliationResultId");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.category = Objects.requireNonNull(category, "category");
        this.status = ExceptionStatus.OPEN;
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public UUID getReconciliationResultId() {
        return reconciliationResultId;
    }

    public ExceptionSeverity getSeverity() {
        return severity;
    }

    public String getCategory() {
        return category;
    }

    public ExceptionStatus getStatus() {
        return status;
    }

    public String getAssignedTo() {
        return assignedTo;
    }

    public String getResolutionNotes() {
        return resolutionNotes;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public String getResolvedBy() {
        return resolvedBy;
    }

    public long getVersion() {
        return version;
    }

    public boolean isOpen() {
        return status == ExceptionStatus.OPEN;
    }

    /**
     * Closes the exception once. The resolution is the audit trail for this action, so a second resolution is
     * rejected instead of overwriting the first one.
     */
    public void resolve(String notes, String operator, Instant now) {
        if (!isOpen()) {
            throw new ExceptionAlreadyResolvedException(id, status);
        }
        this.status = ExceptionStatus.RESOLVED;
        this.resolutionNotes = Objects.requireNonNull(notes, "notes");
        this.resolvedBy = Objects.requireNonNull(operator, "operator");
        this.resolvedAt = Objects.requireNonNull(now, "now");
    }
}
