package com.finflow.transaction.event;

import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.RefundRequestedPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.common.events.TransactionStatusChangedPayload;
import com.finflow.transaction.entity.TransactionEntity;
import com.finflow.transaction.entity.TransactionStatus;
import com.finflow.transaction.outbox.OutboxMessage;
import com.finflow.transaction.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Translates transaction state changes into outbox events. Always called inside the transaction that
 * performed the change, so the event and the row commit (or roll back) together.
 *
 * <p>Every record is keyed by transaction id, which keeps all events of one transaction in the same
 * partition and therefore in order.
 */
@Component
public class TransactionEventPublisher {

    private final OutboxWriter outboxWriter;

    public TransactionEventPublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    public void transactionCreated(TransactionEntity transaction, Instant occurredAt, TraceContext trace) {
        outboxWriter.append(
                new OutboxMessage(
                        KafkaTopics.TRANSACTION_EVENTS,
                        transaction.getId().toString(),
                        transaction.getId(),
                        EventTypes.TRANSACTION_CREATED,
                        new TransactionCreatedPayload(
                                transaction.getId(),
                                transaction.getTransactionRef(),
                                transaction.getCustomerId(),
                                transaction.getAmount(),
                                transaction.getCurrency(),
                                transaction.getPaymentMethod())),
                trace,
                occurredAt);
    }

    public void transactionCancelled(TransactionEntity transaction, Instant occurredAt, TraceContext trace) {
        outboxWriter.append(
                new OutboxMessage(
                        KafkaTopics.TRANSACTION_EVENTS,
                        transaction.getId().toString(),
                        transaction.getId(),
                        EventTypes.TRANSACTION_CANCELLED,
                        new TransactionStatusChangedPayload(
                                transaction.getId(),
                                transaction.getTransactionRef(),
                                TransactionStatus.CANCELLED.name())),
                trace,
                occurredAt);
    }

    /**
     * Asks the Payment Service to compensate a charge that settled after the transaction was cancelled.
     * The transaction stays {@code CANCELLED}; the refund is recorded on its own event.
     */
    public void refundRequested(TransactionEntity transaction, Instant occurredAt, TraceContext trace) {
        outboxWriter.append(
                new OutboxMessage(
                        KafkaTopics.TRANSACTION_EVENTS,
                        transaction.getId().toString(),
                        transaction.getId(),
                        EventTypes.REFUND_REQUESTED,
                        new RefundRequestedPayload(
                                transaction.getId(),
                                transaction.getTransactionRef(),
                                transaction.getAmount(),
                                transaction.getCurrency(),
                                "Refund requested for a cancelled transaction")),
                trace,
                occurredAt);
    }

    /** Emitted when the payment saga moves a transaction into {@code PROCESSING}, {@code SUCCESS} or {@code FAILED}. */
    public void statusChanged(TransactionEntity transaction,
                              TransactionStatus status,
                              Instant occurredAt,
                              TraceContext trace) {
        outboxWriter.append(
                new OutboxMessage(
                        KafkaTopics.TRANSACTION_EVENTS,
                        transaction.getId().toString(),
                        transaction.getId(),
                        EventTypes.TRANSACTION_STATUS_CHANGED,
                        new TransactionStatusChangedPayload(
                                transaction.getId(),
                                transaction.getTransactionRef(),
                                status.name())),
                trace,
                occurredAt);
    }
}
