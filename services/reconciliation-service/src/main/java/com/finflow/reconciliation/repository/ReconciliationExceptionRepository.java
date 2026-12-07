package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.ReconciliationExceptionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ReconciliationExceptionRepository
        extends JpaRepository<ReconciliationExceptionEntity, UUID>,
        JpaSpecificationExecutor<ReconciliationExceptionEntity> {

    @Query("""
            select count(e)
            from ReconciliationExceptionEntity e, ReconciliationResultEntity r
            where r.id = e.reconciliationResultId and r.batchId = :batchId
            """)
    long countByBatchId(@Param("batchId") UUID batchId);
}
