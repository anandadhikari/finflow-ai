package com.finflow.common.events;

/**
 * Stable event type names carried in {@link DomainEvent#eventType()}.
 *
 * <p>Consumers switch on these values, so they are part of the wire contract: rename one and every
 * consumer must be deployed with the new name. Which topic carries which event is a producer
 * decision stored on the outbox row, not encoded here.
 */
public final class EventTypes {

    public static final String TRANSACTION_CREATED = "TransactionCreated";
    public static final String TRANSACTION_CANCELLED = "TransactionCancelled";
    public static final String TRANSACTION_STATUS_CHANGED = "TransactionStatusChanged";

    public static final String PAYMENT_INITIATED = "PaymentInitiated";
    public static final String PAYMENT_SUCCEEDED = "PaymentSucceeded";
    public static final String PAYMENT_FAILED = "PaymentFailed";

    /** Transaction Service asks the Payment Service to compensate a charge that settled after cancellation. */
    public static final String REFUND_REQUESTED = "RefundRequested";
    /** Payment Service confirms the compensating refund; the transaction records it and stays cancelled. */
    public static final String PAYMENT_REFUNDED = "PaymentRefunded";

    /** Reconciliation Service opened an exception for a settlement record that did not match. */
    public static final String RECONCILIATION_EXCEPTION_OPENED = "ReconciliationExceptionOpened";

    /** Reconciliation Service completed a batch; carries the match counts for consumers that need only totals. */
    public static final String SETTLEMENT_BATCH_COMPLETED = "SettlementBatchCompleted";

    /** Notification Service delivered an alert. */
    public static final String NOTIFICATION_SENT = "NotificationSent";
    /** Notification Service exhausted its delivery attempts; the notification is terminal FAILED. */
    public static final String NOTIFICATION_DELIVERY_FAILED = "NotificationDeliveryFailed";

    private EventTypes() {
    }
}
