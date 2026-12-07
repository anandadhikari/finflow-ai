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

    private EventTypes() {
    }
}
