package com.finflow.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Read model of a transaction owned by the Transaction Service, kept up to date from
 * {@code transaction-events}.
 *
 * <p>This table is a projection, never the source of truth: it exists so reconciliation can match without
 * reading another service's database (AGENTS.md rule 2). It can always be rebuilt by replaying events.
 */
@Entity
@Table(name = "internal_transactions")
public class InternalTransactionEntity {

    /** The only internal status that represents settled money. */
    public static final String SETTLED_STATUS = "SUCCESS";

    @Id
    private UUID id;

    @Column(name = "transaction_ref", nullable = false, length = 50, unique = true)
    private String transactionRef;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Required by JPA. */
    protected InternalTransactionEntity() {
    }

    public InternalTransactionEntity(UUID id,
                                     String transactionRef,
                                     UUID customerId,
                                     BigDecimal amount,
                                     String currency,
                                     String status,
                                     Instant occurredAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.transactionRef = Objects.requireNonNull(transactionRef, "transactionRef");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.currency = Objects.requireNonNull(currency, "currency");
        this.status = Objects.requireNonNull(status, "status");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.updatedAt = occurredAt;
    }

    public void applyStatus(String newStatus, Instant now) {
        this.status = Objects.requireNonNull(newStatus, "newStatus");
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public boolean isSettled() {
        return SETTLED_STATUS.equals(status);
    }

    public UUID getId() {
        return id;
    }

    public String getTransactionRef() {
        return transactionRef;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getStatus() {
        return status;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
