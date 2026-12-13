package com.finflow.transaction.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Deletes {@code PUBLISHED} outbox rows after a retention period.
 *
 * <p>Published rows are kept for a while so an incident can still be explained from the table, then removed.
 * {@code PENDING} and {@code FAILED} rows are never touched: they are still work to do. Without this job the
 * table grows with every event the service ever wrote.
 */
@Component
public class OutboxRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(OutboxRetentionJob.class);

    private final OutboxEventRepository repository;
    private final Clock clock;
    private final Duration retention;

    public OutboxRetentionJob(OutboxEventRepository repository,
                              Clock clock,
                              @Value("${finflow.outbox.retention:P7D}") Duration retention) {
        this.repository = repository;
        this.clock = clock;
        this.retention = retention;
    }

    @Scheduled(fixedDelayString = "${finflow.outbox.retention-interval-ms:3600000}",
            initialDelayString = "${finflow.outbox.retention-interval-ms:3600000}")
    @Transactional
    public void removeExpiredRows() {
        Instant cutoff = Instant.now(clock).minus(retention);
        long removed = repository.deleteByStatusAndPublishedAtBefore(OutboxStatus.PUBLISHED, cutoff);
        if (removed > 0) {
            log.info("Removed {} published outbox row(s) older than {}", removed, retention);
        }
    }
}
