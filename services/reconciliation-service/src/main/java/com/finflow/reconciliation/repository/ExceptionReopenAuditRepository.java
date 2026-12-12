package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.ExceptionReopenAuditEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExceptionReopenAuditRepository extends JpaRepository<ExceptionReopenAuditEntity, UUID> {

    List<ExceptionReopenAuditEntity> findByExceptionIdOrderByReopenedAtDesc(UUID exceptionId);
}
