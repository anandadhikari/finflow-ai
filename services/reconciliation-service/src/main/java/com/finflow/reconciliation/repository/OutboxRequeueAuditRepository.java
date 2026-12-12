package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.OutboxRequeueAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OutboxRequeueAuditRepository extends JpaRepository<OutboxRequeueAudit, UUID> {
}
