package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.SettlementBatchEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SettlementBatchRepository extends JpaRepository<SettlementBatchEntity, UUID> {

    Optional<SettlementBatchEntity> findByBatchReference(String batchReference);

    /**
     * Row-locks the batch for a reconciliation run, so two concurrent runs of the same batch cannot both
     * read {@code RECEIVED} and write results.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from SettlementBatchEntity b where b.id = :id")
    Optional<SettlementBatchEntity> lockById(@Param("id") UUID id);
}
