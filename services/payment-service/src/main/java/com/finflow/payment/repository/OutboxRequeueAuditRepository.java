package com.finflow.payment.repository;

import com.finflow.payment.entity.OutboxRequeueAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OutboxRequeueAuditRepository extends JpaRepository<OutboxRequeueAudit, UUID> {
}
