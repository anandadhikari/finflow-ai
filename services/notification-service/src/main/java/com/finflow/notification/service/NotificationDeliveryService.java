package com.finflow.notification.service;

import com.finflow.notification.delivery.NotificationSender;
import com.finflow.notification.entity.NotificationEntity;
import com.finflow.notification.entity.NotificationStatus;
import com.finflow.notification.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Delivers one notification through the sender and records the outcome. No database transaction is held across
 * the adapter call; a failure is recorded and the retry job picks the row up again while the attempt budget lasts.
 */
@Service
public class NotificationDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryService.class);

    private final NotificationRepository notifications;
    private final NotificationSender sender;
    private final NotificationStateWriter stateWriter;
    private final int maxAttempts;

    public NotificationDeliveryService(NotificationRepository notifications,
                                       NotificationSender sender,
                                       NotificationStateWriter stateWriter,
                                       @Value("${finflow.notification.max-attempts:3}") int maxAttempts) {
        this.notifications = notifications;
        this.sender = sender;
        this.stateWriter = stateWriter;
        this.maxAttempts = Math.max(1, maxAttempts);
    }

    public void deliver(UUID notificationId) {
        NotificationEntity notification = notifications.findById(notificationId).orElse(null);
        if (notification == null || notification.getStatus() == NotificationStatus.SENT) {
            return;
        }

        try {
            sender.send(notification);
            stateWriter.markSent(notificationId, Instant.now());
        } catch (ObjectOptimisticLockingFailureException concurrentDelivery) {
            // The consumer and the retry job raced; the other delivery already recorded the outcome.
            log.debug("Notification {} was delivered concurrently", notificationId);
        } catch (RuntimeException failure) {
            log.warn("Notification {} delivery failed: {}", notificationId, failure.toString());
            stateWriter.markFailed(notificationId, failure.getMessage(), maxAttempts);
        }
    }
}
