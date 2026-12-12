package com.finflow.notification.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls the notification outbox on a fixed delay. */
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
            log.warn("Notification outbox poll failed: {}", failure.toString());
        }
    }
}
