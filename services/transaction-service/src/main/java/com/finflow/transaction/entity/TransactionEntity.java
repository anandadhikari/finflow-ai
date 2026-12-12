package com.finflow.transaction.entity;

import com.finflow.transaction.exception.InvalidTransactionStateException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A transaction owned by the Transaction Service. Monetary values are {@link BigDecimal} and
 * {@code NUMERIC(19,2)} in PostgreSQL; this type never stores money as a floating point number.
 */
@Entity
@Table(name = "transactions")
public class TransactionEntity {

    @Id
    private UUID id;

    @Column(name = "transaction_ref", nullable = false, unique = true, length = 50)
    private String transactionRef;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TransactionStatus status;

    @Column(name = "payment_method", nullable = false, length = 30)
    private String paymentMethod;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Set when the payment of a cancelled transaction was compensated; null until then. */
    @Column(name = "refunded_at")
    private Instant refundedAt;

    /** Required by JPA. */
    protected TransactionEntity() {
    }

    public TransactionEntity(UUID id,
                             String transactionRef,
                             UUID customerId,
                             BigDecimal amount,
                             String currency,
                             String paymentMethod,
                             String idempotencyKey,
                             Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.transactionRef = Objects.requireNonNull(transactionRef, "transactionRef");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.currency = Objects.requireNonNull(currency, "currency");
        this.paymentMethod = Objects.requireNonNull(paymentMethod, "paymentMethod");
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
        this.status = TransactionStatus.CREATED;
    }

    /**
     * Cancels a transaction before its payment settles. A transaction already {@code PROCESSING} is also
     * cancellable: its payment may still settle, and the saga compensates that with a refund then.
     *
     * @throws InvalidTransactionStateException if the transaction is terminal or already settled
     */
    public void cancel(Instant now) {
        if (status != TransactionStatus.CREATED && status != TransactionStatus.PROCESSING) {
            throw new InvalidTransactionStateException(id, status, TransactionStatus.CANCELLED);
        }
        this.status = TransactionStatus.CANCELLED;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Cancels a settled transaction as a user-initiated refund. The status becomes {@code CANCELLED} and the
     * compensation is requested separately; {@link #markRefunded(Instant)} records the gateway's confirmation.
     *
     * @throws InvalidTransactionStateException if the transaction is not {@code SUCCESS}
     */
    public void refund(Instant now) {
        if (status != TransactionStatus.SUCCESS) {
            throw new InvalidTransactionStateException(id, status, TransactionStatus.CANCELLED);
        }
        this.status = TransactionStatus.CANCELLED;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Records that a payment which settled after cancellation has been refunded. Cancellation is terminal, so
     * the status does not change; the timestamp makes the compensation observable and the write idempotent.
     *
     * @return true when the refund timestamp was newly recorded
     */
    public boolean markRefunded(Instant now) {
        if (status != TransactionStatus.CANCELLED || refundedAt != null) {
            return false;
        }
        this.refundedAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
        return true;
    }

    /**
     * Moves the transaction to {@code target} as decided by the deterministic saga code.
     *
     * @return true when the state changed, false when it already was {@code target}
     * @throws InvalidTransactionStateException if {@link TransactionStatus#canTransitionTo} rejects it
     */
    public boolean transitionTo(TransactionStatus target, Instant now) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(now, "now");
        if (status == target) {
            return false;
        }
        if (!status.canTransitionTo(target)) {
            throw new InvalidTransactionStateException(id, status, target);
        }
        this.status = target;
        this.updatedAt = now;
        return true;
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

    public TransactionStatus getStatus() {
        return status;
    }

    public String getPaymentMethod() {
        return paymentMethod;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public Instant getRefundedAt() {
        return refundedAt;
    }
}
