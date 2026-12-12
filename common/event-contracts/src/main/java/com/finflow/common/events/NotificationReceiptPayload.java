package com.finflow.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.UUID;

/**
 * Payload of {@link EventTypes#NOTIFICATION_SENT} and {@link EventTypes#NOTIFICATION_DELIVERY_FAILED}.
 *
 * <p>The notification service publishes this after it records a terminal delivery outcome. A failed receipt
 * carries the last error; a sent receipt carries the delivery timestamp.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NotificationReceiptPayload(
        UUID notificationId,
        UUID sourceEventId,
        String channel,
        String recipient,
        String status,
        int attempts,
        Instant deliveredAt,
        String failureReason
) {
}
