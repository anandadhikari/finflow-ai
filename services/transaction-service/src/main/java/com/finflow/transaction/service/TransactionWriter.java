package com.finflow.transaction.service;

import com.finflow.common.events.TraceContext;
import com.finflow.transaction.dto.CreateTransactionRequest;
import com.finflow.transaction.entity.TransactionEntity;
import com.finflow.transaction.event.TransactionEventPublisher;
import com.finflow.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Performs the insert in its own transaction so an idempotency-key collision rolls back only
 * this write. {@link TransactionService} catches the conflict and returns the winner's row.
 *
 * <p>The {@code TransactionCreated} outbox row is written here, inside the same transaction as the
 * insert, so either both exist or neither does (no dual writes).
 */
@Component
public class TransactionWriter {

    private static final int REFERENCE_RANDOM_LENGTH = 16;

    private final TransactionRepository repository;
    private final TransactionEventPublisher eventPublisher;

    public TransactionWriter(TransactionRepository repository, TransactionEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public TransactionEntity create(CreateTransactionRequest request, String idempotencyKey, Instant now) {
        TransactionEntity entity = new TransactionEntity(
                UUID.randomUUID(),
                nextTransactionReference(),
                request.customerId(),
                request.amount(),
                request.currency(),
                request.paymentMethod(),
                idempotencyKey,
                now);
        // flush so the unique constraint on (customer_id, idempotency_key) is checked here
        TransactionEntity stored = repository.saveAndFlush(entity);
        eventPublisher.transactionCreated(stored, now, TraceContext.random());
        return stored;
    }

    private static String nextTransactionReference() {
        String random = UUID.randomUUID().toString().replace("-", "");
        return "TXN-" + random.substring(0, REFERENCE_RANDOM_LENGTH).toUpperCase(Locale.ROOT);
    }
}
