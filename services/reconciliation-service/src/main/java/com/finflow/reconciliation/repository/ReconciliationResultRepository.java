package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.MatchStatus;
import com.finflow.reconciliation.entity.ReconciliationResultEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ReconciliationResultRepository extends JpaRepository<ReconciliationResultEntity, UUID> {

    Page<ReconciliationResultEntity> findByBatchId(UUID batchId, Pageable pageable);

    Page<ReconciliationResultEntity> findByBatchIdAndMatchStatus(UUID batchId,
                                                                MatchStatus matchStatus,
                                                                Pageable pageable);

    /** One row per match status with at least one result, for the batch header. */
    @Query("""
            select r.matchStatus, count(r)
            from ReconciliationResultEntity r
            where r.batchId = :batchId
            group by r.matchStatus
            """)
    List<Object[]> countByMatchStatus(@Param("batchId") UUID batchId);
}
