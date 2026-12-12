package com.finflow.payment.entity;

import com.finflow.payment.exception.InvalidPaymentStateException;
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
 * One payment for one transaction. Money is {@link BigDecimal} / {@code NUMERIC(19,2)}.
 *
 * <p>{@code transactionId} is unique, so even a duplicated create cannot produce two payments for the
 * same transaction. {@code @Version} guards concurrent updates, for example a webhook landing while a
 * retry is in flight.
 */
@Entity
@Table(name = "payments")
public class PaymentEntity {

    @Id
    private UUID id;

    @Column(name = "transaction_id", nullable = false, unique = true)
    private UUID transactionId;

    @Column(name = "transaction_ref", nullable = false, length = 50)
    private String transactionRef;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "gateway_reference", nullable = false, length = 64)
    private String gatewayReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PaymentStatus status;

    @Column(name = "failure_code", length = 50)
    private String failureCode;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Set when a successful charge was compensated; null until then. */
    @Column(name = "refunded_at")
    private Instant refundedAt;

    /** Gateway reference of the credit, used as its idempotency key. */
    @Column(name = "refund_reference", length = 64)
    private String refundReference;

    /** Required by JPA. */
    protected PaymentEntity() {
    }

    public PaymentEntity(UUID id,
                         String gatewayReference,
                         UUID transactionId,
                         String transactionRef,
                         UUID customerId,
                         BigDecimal amount,
                         String currency,
                         Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.gatewayReference = Objects.requireNonNull(gatewayReference, "gatewayReference");
        this.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        this.transactionRef = Objects.requireNonNull(transactionRef, "transactionRef");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.currency = Objects.requireNonNull(currency, "currency");
        this.status = PaymentStatus.PENDING;
        this.attemptNumber = 1;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /**
     * Applies a gateway answer to a pending payment.
     *
     * @throws InvalidPaymentStateException if the payment is already terminal
     */
    public void applyResult(boolean approved, String failureCode, String failureReason, Instant now) {
        if (status != PaymentStatus.PENDING) {
            throw new InvalidPaymentStateException(id, status, "apply a gateway result");
        }
        this.status = approved ? PaymentStatus.SUCCEEDED : PaymentStatus.FAILED;
        this.failureCode = approved ? null : failureCode;
        this.failureReason = approved ? null : failureReason;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Advances a pending payment to its next gateway attempt after a transient failure, so the retry is a
     * new attempt instead of a replay of the one that just failed.
     *
     * @return {@code false} when the attempt budget is spent; the payment stays pending and no further
     *         attempt is started automatically
     * @throws InvalidPaymentStateException if the payment is already terminal
     */
    public boolean beginNextAttempt(int maxAttempts, Instant now) {
        if (status != PaymentStatus.PENDING) {
            throw new InvalidPaymentStateException(id, status, "start another gateway attempt");
        }
        if (attemptNumber >= maxAttempts) {
            return false;
        }
        this.attemptNumber++;
        this.updatedAt = Objects.requireNonNull(now, "now");
        return true;
    }

    /**
     * Prepares an operator-requested retry of a payment that has not settled.
     *
     * <p>A {@code FAILED} payment is bounded by the automated attempt budget, exactly as before: retrying a
     * payment that already collected its answers is a choice the caller makes against a limit.
     *
     * <p>A {@code PENDING} payment is <em>not</em> bounded by that budget. A payment parked pending after its
     * event dead-lettered has already spent the budget inside the automatic path that could not finish, so the
     * budget cannot be the thing that also blocks the only remaining way forward. Each call still records a
     * separate gateway attempt, so the history stays complete.
     *
     * @throws InvalidPaymentStateException if the payment succeeded, or a failed payment has no attempts left
     */
    public void prepareOperatorRetry(int maxAttempts, Instant now) {
        if (status == PaymentStatus.SUCCEEDED) {
            throw new InvalidPaymentStateException(id, status, "retry");
        }
        if (status == PaymentStatus.FAILED && attemptNumber >= maxAttempts) {
            throw new InvalidPaymentStateException(
                    "Payment %s already used %d of %d attempts".formatted(id, attemptNumber, maxAttempts));
        }
        this.status = PaymentStatus.PENDING;
        this.attemptNumber++;
        this.failureCode = null;
        this.failureReason = null;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Marks a successful charge as refunded. Only {@code SUCCEEDED} can be compensated, and the caller has
     * already received the adapter's reference, so a failure here rolls the whole refund back.
     *
     * @throws InvalidPaymentStateException if the payment is not {@code SUCCEEDED}
     */
    public void refund(String refundReference, Instant now) {
        if (status != PaymentStatus.SUCCEEDED) {
            throw new InvalidPaymentStateException(id, status, "refund");
        }
        this.status = PaymentStatus.REFUNDED;
        this.refundReference = Objects.requireNonNull(refundReference, "refundReference");
        this.refundedAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTransactionId() {
        return transactionId;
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

    public String getGatewayReference() {
        return gatewayReference;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public int getAttemptNumber() {
        return attemptNumber;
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

    public String getRefundReference() {
        return refundReference;
    }
}
