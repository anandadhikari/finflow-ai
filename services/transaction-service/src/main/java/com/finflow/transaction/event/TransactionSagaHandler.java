package com.finflow.transaction.event;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.PaymentEventPayload;
import com.finflow.transaction.entity.TransactionEntity;
import com.finflow.transaction.entity.TransactionStatus;
import com.finflow.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies payment outcomes to transactions (the choreography half of the transaction/payment saga).
 *
 * <p>Idempotent by event id. The status change, the dedupe marker and the follow-up outbox event are
 * committed in one local transaction, so a crash can only cause a redelivery, never a double effect.
 */
@Service
public class TransactionSagaHandler {

    private static final Logger log = LoggerFactory.getLogger(TransactionSagaHandler.class);

    private final TransactionRepository repository;
    private final ProcessedEventRepository processedEvents;
    private final TransactionEventPublisher eventPublisher;
    private final Clock clock;
    private final String consumerGroup;

    public TransactionSagaHandler(TransactionRepository repository,
                                  ProcessedEventRepository processedEvents,
                                  TransactionEventPublisher eventPublisher,
                                  Clock clock,
                                  @Value("${finflow.kafka.consumer-group}") String consumerGroup) {
        this.repository = repository;
        this.processedEvents = processedEvents;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.consumerGroup = consumerGroup;
    }

    @Transactional
    public void handle(DomainEvent event) {
        if (processedEvents.existsById(event.eventId())) {
            return;
        }

        TransactionStatus target = targetStatusFor(event.eventType());
        if (target == null) {
            // Another service's event type on this topic: nothing for the transaction saga to do.
            markProcessed(event);
            return;
        }

        UUID transactionId = DomainEventMapper.readPayload(event.payload(), PaymentEventPayload.class)
                .transactionId();
        Optional<TransactionEntity> stored = repository.findById(transactionId);
        if (stored.isEmpty()) {
            log.warn("Ignoring {} for unknown transaction {} (event {})",
                    event.eventType(), transactionId, event.eventId());
            markProcessed(event);
            return;
        }

        TransactionEntity transaction = stored.get();
        if (transaction.getStatus() == TransactionStatus.CANCELLED) {
            log.warn("Ignoring {} for cancelled transaction {}: the payment completed after the cancel "
                            + "and needs a manual refund (event {})",
                    event.eventType(), transactionId, event.eventId());
            markProcessed(event);
            return;
        }

        Instant now = Instant.now(clock);
        if (transaction.transitionTo(target, now)) {
            repository.saveAndFlush(transaction);
            eventPublisher.statusChanged(transaction, target, now, event.trace());
            log.info("Transaction {} moved to {} after {}", transactionId, target, event.eventType());
        }
        markProcessed(event);
    }

    private static TransactionStatus targetStatusFor(String eventType) {
        return switch (eventType) {
            case EventTypes.PAYMENT_INITIATED -> TransactionStatus.PROCESSING;
            case EventTypes.PAYMENT_SUCCEEDED -> TransactionStatus.SUCCESS;
            case EventTypes.PAYMENT_FAILED -> TransactionStatus.FAILED;
            default -> null;
        };
    }

    private void markProcessed(DomainEvent event) {
        processedEvents.insertIfAbsent(event.eventId(), consumerGroup, event.eventType(), Instant.now(clock));
    }
}
