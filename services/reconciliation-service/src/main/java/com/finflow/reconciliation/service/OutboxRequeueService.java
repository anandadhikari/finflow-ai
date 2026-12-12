package com.finflow.reconciliation.service;

import com.finflow.reconciliation.dto.OutboxRequeueResponse;
import com.finflow.reconciliation.entity.OutboxRequeueAudit;
import com.finflow.reconciliation.outbox.OutboxEventEntity;
import com.finflow.reconciliation.outbox.OutboxEventRepository;
import com.finflow.reconciliation.outbox.OutboxStatus;
import com.finflow.reconciliation.repository.OutboxRequeueAuditRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Moves terminal {@code FAILED} outbox rows back to {@code PENDING} so the publisher retries them.
 *
 * <p>Only an operator who has inspected the row should call this, so every attempt is audited with the caller.
 * A row that is missing or not failed is skipped, never mutated.
 */
@Service
public class OutboxRequeueService {

    private static final Logger log = LoggerFactory.getLogger(OutboxRequeueService.class);

    private final OutboxEventRepository outbox;
    private final OutboxRequeueAuditRepository audits;
    private final Clock clock;

    public OutboxRequeueService(OutboxEventRepository outbox,
                                OutboxRequeueAuditRepository audits,
                                Clock clock) {
        this.outbox = outbox;
        this.audits = audits;
        this.clock = clock;
    }

    @Transactional
    public OutboxRequeueResponse requeue(List<UUID> eventIds, String requeuedBy) {
        int requeued = 0;
        int notFailed = 0;
        int notFound = 0;
        Instant now = Instant.now(clock);

        for (UUID eventId : eventIds) {
            Optional<OutboxEventEntity> stored = outbox.findById(eventId);
            if (stored.isEmpty()) {
                notFound++;
                audits.save(new OutboxRequeueAudit(UUID.randomUUID(), eventId, "SKIPPED",
                        "event not found", requeuedBy, now));
                continue;
            }

            OutboxEventEntity row = stored.get();
            if (row.getStatus() != OutboxStatus.FAILED) {
                notFailed++;
                audits.save(new OutboxRequeueAudit(UUID.randomUUID(), eventId, "SKIPPED",
                        "status is " + row.getStatus(), requeuedBy, now));
                continue;
            }

            int previousAttempts = row.getAttempts();
            row.requeue();
            outbox.save(row);
            audits.save(new OutboxRequeueAudit(UUID.randomUUID(), eventId, "REQUEUED",
                    "previous attempts: " + previousAttempts, requeuedBy, now));
            requeued++;
            log.info("Outbox event {} requeued by {}", eventId, requeuedBy);
        }

        return new OutboxRequeueResponse(eventIds.size(), requeued, notFailed, notFound);
    }
}
