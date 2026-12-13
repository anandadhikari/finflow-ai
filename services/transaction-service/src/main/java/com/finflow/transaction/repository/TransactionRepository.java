package com.finflow.transaction.repository;

import com.finflow.transaction.entity.TransactionEntity;
import com.finflow.transaction.entity.TransactionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository
        extends JpaRepository<TransactionEntity, UUID>, JpaSpecificationExecutor<TransactionEntity> {

    /**
     * Idempotency keys are scoped per customer (ADR 0002), so a key reused by a different
     * customer is a different request and never returns another customer's transaction.
     */
    Optional<TransactionEntity> findByIdempotencyKeyAndCustomerId(String idempotencyKey, UUID customerId);

    /** Counts rows in one status that have not changed since {@code cutoff}; used by the stuck-transaction monitor. */
    long countByStatusAndUpdatedAtBefore(TransactionStatus status, Instant cutoff);
}
