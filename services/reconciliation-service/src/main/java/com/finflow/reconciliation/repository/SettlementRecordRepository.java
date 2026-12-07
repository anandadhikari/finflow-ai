package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.SettlementRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SettlementRecordRepository extends JpaRepository<SettlementRecordEntity, UUID> {

    List<SettlementRecordEntity> findByBatchIdOrderByExternalReferenceAsc(UUID batchId);

    long countByBatchId(UUID batchId);
}
