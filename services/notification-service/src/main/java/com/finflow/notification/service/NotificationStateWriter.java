package com.finflow.notification.service;

import com.finflow.notification.entity.NotificationEntity;
import com.finflow.notification.event.NotificationEventPublisher;
import com.finflow.notification.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/** Short transactions for delivery outcomes, kept out of the adapter call. */
@Service
public class NotificationStateWriter {

    private final NotificationRepository notifications;
    private final NotificationEventPublisher eventPublisher;

    public NotificationStateWriter(NotificationRepository notifications,
                                   NotificationEventPublisher eventPublisher) {
        this.notifications = notifications;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public void markSent(UUID notificationId, Instant now) {
        notifications.findById(notificationId).ifPresent(notification -> {
            notification.markSent(now);
            eventPublisher.sent(notification, now);
        });
    }

    @Transactional
    public void markFailed(UUID notificationId, String reason, int maxAttempts) {
        notifications.findById(notificationId).ifPresent(notification -> {
            boolean terminal = notification.markFailed(reason, maxAttempts);
            if (terminal) {
                eventPublisher.failed(notification, Instant.now());
                org.slf4j.LoggerFactory.getLogger(NotificationStateWriter.class).error(
                        "Notification {} exhausted {} delivery attempts and is now FAILED: {}",
                        notificationId, maxAttempts, reason);
            }
        });
    }
}
