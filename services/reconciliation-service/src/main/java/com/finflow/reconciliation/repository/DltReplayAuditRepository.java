package com.finflow.reconciliation.repository;

import com.finflow.reconciliation.entity.DltReplayAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DltReplayAuditRepository extends JpaRepository<DltReplayAudit, UUID> {
}
