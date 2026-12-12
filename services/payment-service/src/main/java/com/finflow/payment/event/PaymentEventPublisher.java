package com.finflow.payment.event;

import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.PaymentEventPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.outbox.OutboxMessage;
import com.finflow.payment.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Turns payment state changes into outbox events. Called inside the transaction that changed the
 * payment, so the event and the row commit together.
 *
 * <p>Records are keyed by transaction id: the transaction is the saga, so its events stay in order even
 * though the aggregate of each event is the payment.
 */
@Component
public class PaymentEventPublisher {

    private final OutboxWriter outboxWriter;

    public PaymentEventPublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    public void paymentInitiated(PaymentEntity payment, TraceContext trace, Instant occurredAt) {
        append(EventTypes.PAYMENT_INITIATED, payment, trace, occurredAt);
    }

    public void paymentSucceeded(PaymentEntity payment, TraceContext trace, Instant occurredAt) {
        append(EventTypes.PAYMENT_SUCCEEDED, payment, trace, occurredAt);
    }

    public void paymentFailed(PaymentEntity payment, TraceContext trace, Instant occurredAt) {
        append(EventTypes.PAYMENT_FAILED, payment, trace, occurredAt);
    }

    public void paymentRefunded(PaymentEntity payment, TraceContext trace, Instant occurredAt) {
        append(EventTypes.PAYMENT_REFUNDED, payment, trace, occurredAt);
    }

    private void append(String eventType, PaymentEntity payment, TraceContext trace, Instant occurredAt) {
        outboxWriter.append(
                new OutboxMessage(
                        KafkaTopics.PAYMENT_EVENTS,
                        payment.getTransactionId().toString(),
                        payment.getId(),
                        eventType,
                        new PaymentEventPayload(
                                payment.getId(),
                                payment.getTransactionId(),
                                payment.getTransactionRef(),
                                payment.getStatus().name(),
                                payment.getAmount(),
                                payment.getCurrency(),
                                payment.getFailureCode(),
                                payment.getFailureReason(),
                                payment.getAttemptNumber())),
                trace,
                occurredAt);
    }
}
