package com.finflow.payment.service;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.event.ProcessedEventRepository;
import org.springframework.stereotype.Component;

/**
 * Reacts to {@code transaction-events}: a created transaction becomes a payment, everything else on the
 * topic (status changes the Transaction Service emits for its own consumers) is acknowledged and ignored.
 */
@Component
public class PaymentOrchestrator {

    private final ProcessedEventRepository processedEvents;
    private final PaymentStateWriter stateWriter;
    private final PaymentProcessor processor;

    public PaymentOrchestrator(ProcessedEventRepository processedEvents,
                               PaymentStateWriter stateWriter,
                               PaymentProcessor processor) {
        this.processedEvents = processedEvents;
        this.stateWriter = stateWriter;
        this.processor = processor;
    }

    public void handleTransactionEvent(DomainEvent event) {
        if (!EventTypes.TRANSACTION_CREATED.equals(event.eventType())) {
            stateWriter.markProcessed(event);
            return;
        }
        if (processedEvents.existsById(event.eventId())) {
            return;
        }

        TransactionCreatedPayload payload =
                DomainEventMapper.readPayload(event.payload(), TransactionCreatedPayload.class);
        PaymentIntent intent = new PaymentIntent(
                payload.transactionId(),
                payload.transactionRef(),
                payload.customerId(),
                payload.amount(),
                payload.currency());

        PaymentEntity payment = stateWriter.ensurePayment(intent, event.trace());
        if (payment.getStatus() != PaymentStatus.PENDING) {
            // Already settled: this is a redelivery of an event whose effect the outbox already recorded.
            stateWriter.markProcessed(event);
            return;
        }
        processor.chargeForEvent(event, payment);
    }
}
