package com.finflow.transaction.repository;

import com.finflow.transaction.entity.OutboxRequeueAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OutboxRequeueAuditRepository extends JpaRepository<OutboxRequeueAudit, UUID> {
}
