package com.finflow.payment.event;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.KafkaTopics;
import com.finflow.payment.service.PaymentOrchestrator;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code transaction-events}. Failures are retried with a bounded backoff and then sent to
 * {@code transaction-events.DLT}; an unreadable record goes straight to the DLT.
 */
@Component
public class TransactionEventConsumer {

    private final PaymentOrchestrator orchestrator;

    public TransactionEventConsumer(PaymentOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @KafkaListener(topics = KafkaTopics.TRANSACTION_EVENTS, groupId = "${finflow.kafka.consumer-group}")
    public void onTransactionEvent(String message) {
        orchestrator.handleTransactionEvent(parse(message));
    }

    private static DomainEvent parse(String message) {
        try {
            return DomainEventMapper.read(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unreadable transaction event", exception);
        }
    }
}
