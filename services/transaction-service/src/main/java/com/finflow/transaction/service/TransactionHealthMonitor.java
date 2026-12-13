package com.finflow.transaction.service;

import com.finflow.transaction.entity.TransactionStatus;
import com.finflow.transaction.repository.TransactionRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Detects transactions that are stuck in {@code PROCESSING}.
 *
 * <p>A transaction that never receives a payment outcome stays {@code PROCESSING} forever: the saga has no
 * timeout. This monitor does not change any state, because a timeout decision is a business decision that must
 * stay explicit. It makes the condition visible instead: it logs the count at WARN and increments
 * {@code finflow.transaction.stuck}, so an alert can fire before a customer complains.
 */
@Component
public class TransactionHealthMonitor {

    private static final Logger log = LoggerFactory.getLogger(TransactionHealthMonitor.class);

    private final TransactionRepository repository;
    private final Clock clock;
    private final Duration threshold;
    private final Counter stuck;

    public TransactionHealthMonitor(TransactionRepository repository,
                                    Clock clock,
                                    MeterRegistry meterRegistry,
                                    @Value("${finflow.transaction.stuck-threshold:PT5M}") Duration threshold) {
        this.repository = repository;
        this.clock = clock;
        this.threshold = threshold;
        this.stuck = Counter.builder("finflow.transaction.stuck")
                .description("Transactions found stuck in PROCESSING past the threshold")
                .register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${finflow.transaction.stuck-check-interval-ms:60000}",
            initialDelayString = "${finflow.transaction.stuck-check-interval-ms:60000}")
    public void reportStuckTransactions() {
        Instant cutoff = Instant.now(clock).minus(threshold);
        long count = repository.countByStatusAndUpdatedAtBefore(TransactionStatus.PROCESSING, cutoff);
        if (count > 0) {
            stuck.increment(count);
            log.warn("{} transaction(s) have been PROCESSING for more than {}", count, threshold);
        }
    }
}
