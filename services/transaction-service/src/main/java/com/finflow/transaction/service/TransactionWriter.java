package com.finflow.transaction.service;

import com.finflow.transaction.dto.CreateTransactionRequest;
import com.finflow.transaction.entity.IdempotencyKeyEntity;
import com.finflow.transaction.entity.TransactionEntity;
import com.finflow.transaction.event.TransactionEventPublisher;
import com.finflow.transaction.repository.IdempotencyKeyRepository;
import com.finflow.transaction.repository.TransactionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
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
    private final IdempotencyKeyRepository idempotencyKeys;
    private final TransactionEventPublisher eventPublisher;
    private final TraceProvider traceProvider;
    private final Duration ttl;

    public TransactionWriter(TransactionRepository repository,
                             IdempotencyKeyRepository idempotencyKeys,
                             TransactionEventPublisher eventPublisher,
                             TraceProvider traceProvider,
                             @Value("${finflow.idempotency.ttl:PT24H}") Duration ttl) {
        this.repository = repository;
        this.idempotencyKeys = idempotencyKeys;
        this.eventPublisher = eventPublisher;
        this.traceProvider = traceProvider;
        this.ttl = ttl;
    }

    @Transactional
    public TransactionEntity create(CreateTransactionRequest request, String idempotencyKey, Instant now) {
        // Clear any expired lock so the key can be reused; the transaction it pointed at is kept.
        idempotencyKeys.deleteByExpiresAtBefore(now);
        idempotencyKeys.deleteByCustomerIdAndIdempotencyKeyAndExpiresAtLessThanEqual(
                request.customerId(), idempotencyKey, now);

        TransactionEntity entity = new TransactionEntity(
                UUID.randomUUID(),
                nextTransactionReference(),
                request.customerId(),
                request.amount(),
                request.currency(),
                request.paymentMethod(),
                idempotencyKey,
                now);
        // flush so the unique constraint on id (and the idempotency key unique index) is checked here
        TransactionEntity stored = repository.saveAndFlush(entity);
        idempotencyKeys.saveAndFlush(new IdempotencyKeyEntity(
                UUID.randomUUID(),
                request.customerId(),
                idempotencyKey,
                stored.getId(),
                now,
                now.plus(ttl)));
        eventPublisher.transactionCreated(stored, now, traceProvider.current());
        return stored;
    }

    private static String nextTransactionReference() {
        String random = UUID.randomUUID().toString().replace("-", "");
        return "TXN-" + random.substring(0, REFERENCE_RANDOM_LENGTH).toUpperCase(Locale.ROOT);
    }
}
