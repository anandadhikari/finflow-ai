package com.finflow.payment.repository;

import com.finflow.payment.entity.DltReplayAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DltReplayAuditRepository extends JpaRepository<DltReplayAudit, UUID> {
}
