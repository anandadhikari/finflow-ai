package com.finflow.transaction.service;

import com.finflow.transaction.repository.IdempotencyKeyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Deletes idempotency locks whose TTL has passed. The transactions themselves are never touched, so the original
 * response remains readable; only the ability to replay it with the same key expires. After cleanup, the key can
 * be reused for a new request.
 */
@Component
public class IdempotencyCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanupJob.class);

    private final IdempotencyKeyRepository keys;

    public IdempotencyCleanupJob(IdempotencyKeyRepository keys) {
        this.keys = keys;
    }

    @Scheduled(fixedDelayString = "${finflow.idempotency.cleanup-interval-ms:3600000}")
    @Transactional
    public void removeExpiredKeys() {
        long removed = keys.deleteByExpiresAtBefore(Instant.now());
        if (removed > 0) {
            log.info("Removed {} expired idempotency key(s)", removed);
        }
    }
}
