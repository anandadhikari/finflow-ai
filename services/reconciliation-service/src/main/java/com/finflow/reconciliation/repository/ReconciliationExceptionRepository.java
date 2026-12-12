package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.ExceptionStatus;
import com.finflow.reconciliation.entity.ReconciliationExceptionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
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

    @Query("""
            select e.severity, count(e)
            from ReconciliationExceptionEntity e
            where e.status = :status
            group by e.severity
            """)
    List<Object[]> countByStatusAndSeverity(@Param("status") ExceptionStatus status);

    @Query("""
            select e.category, count(e)
            from ReconciliationExceptionEntity e
            where e.status = :status
            group by e.category
            """)
    List<Object[]> countByStatusAndCategory(@Param("status") ExceptionStatus status);

    @Query("""
            select e.category, count(e)
            from ReconciliationExceptionEntity e
            where e.createdAt >= :from and e.createdAt < :to
            group by e.category
            """)
    List<Object[]> countCreatedBetweenByCategory(@Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select min(e.createdAt)
            from ReconciliationExceptionEntity e
            where e.status = :status
            """)
    Instant oldestCreatedAt(@Param("status") ExceptionStatus status);
}
