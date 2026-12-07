package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.InternalTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InternalTransactionRepository extends JpaRepository<InternalTransactionEntity, UUID> {

    Optional<InternalTransactionEntity> findByTransactionRef(String transactionRef);

    List<InternalTransactionEntity> findByTransactionRefIn(Collection<String> transactionRefs);

    /** Half-open window: {@code from} inclusive, {@code to} exclusive. */
    List<InternalTransactionEntity> findByStatusAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(
            String status, Instant from, Instant to);
}
