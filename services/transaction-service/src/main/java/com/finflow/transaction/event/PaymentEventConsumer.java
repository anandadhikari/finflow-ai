package com.finflow.transaction.event;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.KafkaTopics;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code payment-events} and hands each event to the saga.
 *
 * <p>Failures are retried with a bounded backoff and then published to {@code payment-events.DLT} by the
 * container's error handler. An unreadable record is not retryable, so it goes to the DLT immediately.
 */
@Component
public class PaymentEventConsumer {

    private final TransactionSagaHandler sagaHandler;

    public PaymentEventConsumer(TransactionSagaHandler sagaHandler) {
        this.sagaHandler = sagaHandler;
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_EVENTS, groupId = "${finflow.kafka.consumer-group}")
    public void onPaymentEvent(String message) {
        sagaHandler.handle(parse(message));
    }

    private static DomainEvent parse(String message) {
        try {
            return DomainEventMapper.read(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unreadable payment event", exception);
        }
    }
}
