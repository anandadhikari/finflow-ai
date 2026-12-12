package com.finflow.notification.delivery;

import com.finflow.notification.entity.NotificationEntity;

/** Delivery port. The adapter is chosen from configuration; without a provider it logs the delivery. */
public interface NotificationSender {

    /**
     * Delivers one notification.
     *
     * @throws RuntimeException when delivery failed; the caller records the attempt and retries later
     */
    void send(NotificationEntity notification);
}
