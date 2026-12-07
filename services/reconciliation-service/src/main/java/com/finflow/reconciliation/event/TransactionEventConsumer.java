package com.finflow.reconciliation.event;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.KafkaTopics;
import com.finflow.reconciliation.service.InternalTransactionProjector;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Feeds the internal-transaction projection from {@code transaction-events}. Bounded retries then
 * {@code transaction-events.DLT}; unreadable JSON goes straight to the DLT.
 */
@Component
public class TransactionEventConsumer {

    private final InternalTransactionProjector projector;

    public TransactionEventConsumer(InternalTransactionProjector projector) {
        this.projector = projector;
    }

    @KafkaListener(topics = KafkaTopics.TRANSACTION_EVENTS, groupId = "${finflow.kafka.consumer-group}")
    public void onTransactionEvent(String message) {
        projector.apply(parse(message));
    }

    private static DomainEvent parse(String message) {
        try {
            return DomainEventMapper.read(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unreadable transaction event", exception);
        }
    }
}
