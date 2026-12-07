package com.finflow.reconciliation.service;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.TransactionCreatedPayload;
import com.finflow.common.events.TransactionStatusChangedPayload;
import com.finflow.reconciliation.entity.InternalTransactionEntity;
import com.finflow.reconciliation.event.ProcessedEventRepository;
import com.finflow.reconciliation.repository.InternalTransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Keeps the internal-transaction projection up to date from {@code transaction-events}.
 *
 * <p>Idempotent by event id: the dedupe marker is committed in the same transaction as the projection
 * change, so a redelivered event cannot duplicate or double-apply a transaction.
 */
@Service
public class InternalTransactionProjector {

    private static final Logger log = LoggerFactory.getLogger(InternalTransactionProjector.class);

    private final InternalTransactionRepository repository;
    private final ProcessedEventRepository processedEvents;
    private final Clock clock;
    private final String consumerGroup;

    public InternalTransactionProjector(InternalTransactionRepository repository,
                                        ProcessedEventRepository processedEvents,
                                        Clock clock,
                                        @Value("${finflow.kafka.consumer-group}") String consumerGroup) {
        this.repository = repository;
        this.processedEvents = processedEvents;
        this.clock = clock;
        this.consumerGroup = consumerGroup;
    }

    @Transactional
    public void apply(DomainEvent event) {
        if (processedEvents.existsById(event.eventId())) {
            return;
        }

        switch (event.eventType()) {
            case EventTypes.TRANSACTION_CREATED -> applyCreated(event);
            case EventTypes.TRANSACTION_STATUS_CHANGED, EventTypes.TRANSACTION_CANCELLED ->
                    applyStatusChange(event);
            default -> {
                // Not a transaction event this projection cares about.
            }
        }

        processedEvents.insertIfAbsent(event.eventId(), consumerGroup, event.eventType(), Instant.now(clock));
    }

    private void applyCreated(DomainEvent event) {
        TransactionCreatedPayload payload =
                DomainEventMapper.readPayload(event.payload(), TransactionCreatedPayload.class);
        if (repository.findById(payload.transactionId()).isPresent()) {
            return;
        }
        repository.save(new InternalTransactionEntity(
                payload.transactionId(),
                payload.transactionRef(),
                payload.customerId(),
                payload.amount(),
                payload.currency(),
                "CREATED",
                event.occurredAt()));
    }

    private void applyStatusChange(DomainEvent event) {
        TransactionStatusChangedPayload payload =
                DomainEventMapper.readPayload(event.payload(), TransactionStatusChangedPayload.class);
        Optional<InternalTransactionEntity> stored = repository.findById(payload.transactionId());
        if (stored.isEmpty()) {
            log.warn("Ignoring {} for transaction {} that the projection has not seen yet",
                    event.eventType(), payload.transactionId());
            return;
        }
        stored.get().applyStatus(payload.status(), Instant.now(clock));
    }
}
