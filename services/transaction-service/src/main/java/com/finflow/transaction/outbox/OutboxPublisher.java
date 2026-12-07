package com.finflow.transaction.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls the outbox on a fixed delay. Kept separate from {@link OutboxBatchPublisher} so the batch
 * method runs through the Spring transaction proxy.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxBatchPublisher batchPublisher;

    public OutboxPublisher(OutboxBatchPublisher batchPublisher) {
        this.batchPublisher = batchPublisher;
    }

    @Scheduled(fixedDelayString = "${finflow.outbox.poll-interval-ms:1000}")
    public void publishPendingEvents() {
        try {
            batchPublisher.publishBatch();
        } catch (RuntimeException failure) {
            log.warn("Outbox poll failed: {}", failure.toString());
        }
    }
}
