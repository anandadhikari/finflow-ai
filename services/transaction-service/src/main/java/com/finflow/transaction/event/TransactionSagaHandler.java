package com.finflow.transaction.event;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.PaymentEventPayload;
import com.finflow.transaction.service.SettlementMetrics;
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
 *
 * <p>A payment that settles after its transaction was cancelled is compensated: this handler publishes
 * {@code RefundRequested}, the Payment Service refunds the charge and answers {@code PaymentRefunded}, and the
 * transaction records {@code refundedAt}. Cancellation remains the terminal status; the refund is a separate,
 * observable fact rather than a new state that would imply the customer was never charged.
 */
@Service
public class TransactionSagaHandler {

    private static final Logger log = LoggerFactory.getLogger(TransactionSagaHandler.class);

    private final TransactionRepository repository;
    private final ProcessedEventRepository processedEvents;
    private final TransactionEventPublisher eventPublisher;
    private final SettlementMetrics settlementMetrics;
    private final Clock clock;
    private final String consumerGroup;

    public TransactionSagaHandler(TransactionRepository repository,
                                  ProcessedEventRepository processedEvents,
                                  TransactionEventPublisher eventPublisher,
                                  SettlementMetrics settlementMetrics,
                                  Clock clock,
                                  @Value("${finflow.kafka.consumer-group}") String consumerGroup) {
        this.repository = repository;
        this.processedEvents = processedEvents;
        this.eventPublisher = eventPublisher;
        this.settlementMetrics = settlementMetrics;
        this.clock = clock;
        this.consumerGroup = consumerGroup;
    }

    @Transactional
    public void handle(DomainEvent event) {
        if (processedEvents.existsById(event.eventId())) {
            return;
        }

        if (EventTypes.PAYMENT_REFUNDED.equals(event.eventType())) {
            recordRefund(event);
            markProcessed(event);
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
        Instant now = Instant.now(clock);

        if (transaction.getStatus() == TransactionStatus.CANCELLED) {
            if (target == TransactionStatus.SUCCESS && transaction.getRefundedAt() == null) {
                eventPublisher.refundRequested(transaction, now, event.trace());
                log.info("Transaction {} was cancelled before its payment settled; requested a refund (event {})",
                        transactionId, event.eventId());
            } else {
                log.info("Ignoring {} for cancelled transaction {} (event {})",
                        event.eventType(), transactionId, event.eventId());
            }
            markProcessed(event);
            return;
        }

        if (transaction.transitionTo(target, now)) {
            repository.saveAndFlush(transaction);
            eventPublisher.statusChanged(transaction, target, now, event.trace());
            settlementMetrics.record(target, java.time.Duration.between(transaction.getCreatedAt(), now));
            log.info("Transaction {} moved to {} after {}", transactionId, target, event.eventType());
        }
        markProcessed(event);
    }

    /** Records the Payment Service's confirmation without changing the terminal {@code CANCELLED} status. */
    private void recordRefund(DomainEvent event) {
        UUID transactionId = DomainEventMapper.readPayload(event.payload(), PaymentEventPayload.class)
                .transactionId();
        Optional<TransactionEntity> stored = repository.findById(transactionId);
        if (stored.isEmpty()) {
            log.warn("Ignoring {} for unknown transaction {} (event {})",
                    event.eventType(), transactionId, event.eventId());
            return;
        }

        TransactionEntity transaction = stored.get();
        if (transaction.getStatus() != TransactionStatus.CANCELLED) {
            log.warn("Ignoring {} for transaction {} in status {} (event {})",
                    event.eventType(), transactionId, transaction.getStatus(), event.eventId());
            return;
        }

        if (transaction.markRefunded(Instant.now(clock))) {
            repository.saveAndFlush(transaction);
            log.info("Transaction {} recorded its refund (event {})", transactionId, event.eventId());
        }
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
