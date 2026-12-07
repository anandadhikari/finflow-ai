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

/** One line of a settlement file exactly as the source reported it. */
@Entity
@Table(name = "settlement_records")
public class SettlementRecordEntity {

    @Id
    private UUID id;

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "external_reference", nullable = false, length = 64)
    private String externalReference;

    @Column(name = "transaction_reference", nullable = false, length = 50)
    private String transactionReference;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "settlement_status", nullable = false, length = 20)
    private SettlementStatus settlementStatus;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Required by JPA. */
    protected SettlementRecordEntity() {
    }

    public SettlementRecordEntity(UUID id,
                                  UUID batchId,
                                  String externalReference,
                                  String transactionReference,
                                  BigDecimal amount,
                                  String currency,
                                  SettlementStatus settlementStatus,
                                  Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.batchId = Objects.requireNonNull(batchId, "batchId");
        this.externalReference = Objects.requireNonNull(externalReference, "externalReference");
        this.transactionReference = Objects.requireNonNull(transactionReference, "transactionReference");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.currency = Objects.requireNonNull(currency, "currency");
        this.settlementStatus = Objects.requireNonNull(settlementStatus, "settlementStatus");
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public String getExternalReference() {
        return externalReference;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public SettlementStatus getSettlementStatus() {
        return settlementStatus;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
