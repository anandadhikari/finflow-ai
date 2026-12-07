package com.finflow.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** One uploaded settlement file. Uploading identical content for the same source and date is the same batch. */
@Entity
@Table(name = "settlement_batches")
public class SettlementBatchEntity {

    @Id
    private UUID id;

    @Column(name = "batch_reference", nullable = false, length = 64, unique = true)
    private String batchReference;

    @Column(name = "source", nullable = false, length = 50)
    private String source;

    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;

    @Column(name = "file_checksum", nullable = false, length = 64)
    private String fileChecksum;

    @Column(name = "total_records", nullable = false)
    private int totalRecords;

    @Column(name = "matched_records", nullable = false)
    private int matchedRecords;

    @Column(name = "unmatched_records", nullable = false)
    private int unmatchedRecords;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private BatchStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    /** Required by JPA. */
    protected SettlementBatchEntity() {
    }

    public SettlementBatchEntity(UUID id,
                                 String batchReference,
                                 String source,
                                 LocalDate businessDate,
                                 String fileChecksum,
                                 int totalRecords,
                                 Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.batchReference = Objects.requireNonNull(batchReference, "batchReference");
        this.source = Objects.requireNonNull(source, "source");
        this.businessDate = Objects.requireNonNull(businessDate, "businessDate");
        this.fileChecksum = Objects.requireNonNull(fileChecksum, "fileChecksum");
        this.totalRecords = totalRecords;
        this.status = BatchStatus.RECEIVED;
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    /** Records the outcome of a completed run. Counts settlement records only, not findings. */
    public void complete(int total, int matched, Instant now) {
        this.totalRecords = total;
        this.matchedRecords = matched;
        this.unmatchedRecords = total - matched;
        this.status = BatchStatus.COMPLETED;
        this.completedAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public String getBatchReference() {
        return batchReference;
    }

    public String getSource() {
        return source;
    }

    public LocalDate getBusinessDate() {
        return businessDate;
    }

    public String getFileChecksum() {
        return fileChecksum;
    }

    public int getTotalRecords() {
        return totalRecords;
    }

    public int getMatchedRecords() {
        return matchedRecords;
    }

    public int getUnmatchedRecords() {
        return unmatchedRecords;
    }

    public BatchStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
