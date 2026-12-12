package com.finflow.notification.service;

import com.finflow.notification.entity.NotificationStatus;
import com.finflow.notification.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Retries notifications whose delivery failed and pending rows old enough that the consumer's own attempt must
 * have finished (a crash between the database commit and the adapter call would otherwise strand them).
 * Bounded by {@code finflow.notification.max-attempts}; the terminal row stays {@code FAILED}.
 */
@Component
public class NotificationRetryJob {

    private static final Logger log = LoggerFactory.getLogger(NotificationRetryJob.class);
    private static final long STALE_PENDING_SECONDS = 30;

    private final NotificationRepository notifications;
    private final NotificationDeliveryService deliveryService;
    private final int maxAttempts;

    public NotificationRetryJob(NotificationRepository notifications,
                                NotificationDeliveryService deliveryService,
                                @Value("${finflow.notification.max-attempts:3}") int maxAttempts) {
        this.notifications = notifications;
        this.deliveryService = deliveryService;
        this.maxAttempts = Math.max(1, maxAttempts);
    }

    @Scheduled(fixedDelayString = "${finflow.notification.retry-interval-ms:30000}")
    public void retryUndelivered() {
        Instant staleBefore = Instant.now().minus(STALE_PENDING_SECONDS, ChronoUnit.SECONDS);
        var retryable = notifications.findRetryable(
                maxAttempts, NotificationStatus.FAILED, NotificationStatus.PENDING, staleBefore);
        if (!retryable.isEmpty()) {
            log.info("Retrying {} notification(s)", retryable.size());
            retryable.forEach(notification -> deliveryService.deliver(notification.getId()));
        }
    }
}
