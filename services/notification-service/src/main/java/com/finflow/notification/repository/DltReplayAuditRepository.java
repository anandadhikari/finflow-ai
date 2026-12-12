package com.finflow.notification.repository;

import com.finflow.notification.entity.DltReplayAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DltReplayAuditRepository extends JpaRepository<DltReplayAudit, UUID> {
}
