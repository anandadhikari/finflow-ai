package com.finflow.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Outcome of matching one settlement record, or of a missing settlement record. Immutable once written;
 * a re-run cannot duplicate a result because of the unique indexes in the migration.
 */
@Entity
@Table(name = "reconciliation_results")
public class ReconciliationResultEntity {

    private static final int MAX_REASON_LENGTH = 255;

    @Id
    private UUID id;

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "settlement_record_id")
    private UUID settlementRecordId;

    @Column(name = "transaction_reference", nullable = false, length = 50)
    private String transactionReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_status", nullable = false, length = 30)
    private MatchStatus matchStatus;

    @Column(name = "mismatch_reason", length = MAX_REASON_LENGTH)
    private String mismatchReason;

    @Column(name = "expected_amount", precision = 19, scale = 2)
    private BigDecimal expectedAmount;

    @Column(name = "actual_amount", precision = 19, scale = 2)
    private BigDecimal actualAmount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Required by JPA. */
    protected ReconciliationResultEntity() {
    }

    public ReconciliationResultEntity(UUID id,
                                      UUID batchId,
                                      UUID settlementRecordId,
                                      String transactionReference,
                                      MatchStatus matchStatus,
                                      String mismatchReason,
                                      BigDecimal expectedAmount,
                                      BigDecimal actualAmount,
                                      Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.batchId = Objects.requireNonNull(batchId, "batchId");
        this.settlementRecordId = settlementRecordId;
        this.transactionReference = Objects.requireNonNull(transactionReference, "transactionReference");
        this.matchStatus = Objects.requireNonNull(matchStatus, "matchStatus");
        this.mismatchReason = mismatchReason == null
                ? null
                : mismatchReason.substring(0, Math.min(mismatchReason.length(), MAX_REASON_LENGTH));
        this.expectedAmount = expectedAmount;
        this.actualAmount = actualAmount;
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public UUID getSettlementRecordId() {
        return settlementRecordId;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public MatchStatus getMatchStatus() {
        return matchStatus;
    }

    public String getMismatchReason() {
        return mismatchReason;
    }

    public BigDecimal getExpectedAmount() {
        return expectedAmount;
    }

    public BigDecimal getActualAmount() {
        return actualAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
