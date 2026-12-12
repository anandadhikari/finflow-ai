package com.finflow.notification.dto;

import com.finflow.notification.entity.NotificationEntity;
import com.finflow.notification.entity.NotificationChannel;
import com.finflow.notification.entity.NotificationStatus;

import java.time.Instant;
import java.util.UUID;

/** One notification as the API exposes it: the delivery outcome, never a provider secret. */
public record NotificationResponse(
        UUID id,
        UUID eventId,
        UUID exceptionId,
        String transactionReference,
        NotificationChannel channel,
        String recipient,
        String subject,
        String body,
        NotificationStatus status,
        int attempts,
        String lastError,
        Instant createdAt,
        Instant sentAt
) {

    public static NotificationResponse from(NotificationEntity notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getEventId(),
                notification.getExceptionId(),
                notification.getTransactionReference(),
                notification.getChannel(),
                notification.getRecipient(),
                notification.getSubject(),
                notification.getBody(),
                notification.getStatus(),
                notification.getAttempts(),
                notification.getLastError(),
                notification.getCreatedAt(),
                notification.getSentAt());
    }
}
