package com.finflow.transaction.repository;

import com.finflow.transaction.entity.TransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository
        extends JpaRepository<TransactionEntity, UUID>, JpaSpecificationExecutor<TransactionEntity> {

    /**
     * Idempotency keys are scoped per customer (ADR 0002), so a key reused by a different
     * customer is a different request and never returns another customer's transaction.
     */
    Optional<TransactionEntity> findByIdempotencyKeyAndCustomerId(String idempotencyKey, UUID customerId);
}
