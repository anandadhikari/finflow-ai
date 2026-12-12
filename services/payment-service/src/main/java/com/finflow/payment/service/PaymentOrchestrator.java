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
 * Reacts to {@code transaction-events}: a created transaction becomes a payment, a refund request compensates an
 * already settled payment, and everything else on the topic is acknowledged and ignored.
 */
@Component
public class PaymentOrchestrator {

    private final ProcessedEventRepository processedEvents;
    private final PaymentStateWriter stateWriter;
    private final PaymentProcessor processor;
    private final PaymentRefundService refundService;

    public PaymentOrchestrator(ProcessedEventRepository processedEvents,
                               PaymentStateWriter stateWriter,
                               PaymentProcessor processor,
                               PaymentRefundService refundService) {
        this.processedEvents = processedEvents;
        this.stateWriter = stateWriter;
        this.processor = processor;
        this.refundService = refundService;
    }

    public void handleTransactionEvent(DomainEvent event) {
        if (processedEvents.existsById(event.eventId())) {
            return;
        }
        switch (event.eventType()) {
            case EventTypes.TRANSACTION_CREATED -> handleCreated(event);
            case EventTypes.REFUND_REQUESTED -> refundService.refund(event);
            default -> stateWriter.markProcessed(event);
        }
    }

    private void handleCreated(DomainEvent event) {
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
