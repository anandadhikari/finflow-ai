package com.finflow.notification.service;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.EventTypes;
import com.finflow.common.events.ReconciliationExceptionOpenedPayload;
import com.finflow.notification.entity.NotificationChannel;
import com.finflow.notification.entity.NotificationEntity;
import com.finflow.notification.entity.ProcessedEventEntity;
import com.finflow.notification.repository.NotificationRepository;
import com.finflow.notification.repository.ProcessedEventRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Creates at most one notification per consumed event.
 *
 * <p>The processed-event marker and the notification commit together, so a redelivered event finds the marker
 * and does nothing. Unknown event types on the topic are acknowledged rather than dead-lettered: consumers ignore
 * event types they do not handle, which keeps producers free to add new ones.
 */
@Service
public class NotificationIngestionService {

    private static final int MAX_BODY_LENGTH = 2000;

    private final NotificationRepository notifications;
    private final ProcessedEventRepository processedEvents;
    private final String recipient;
    private final NotificationChannel channel;
    private final String consumerGroup;

    public NotificationIngestionService(NotificationRepository notifications,
                                        ProcessedEventRepository processedEvents,
                                        @Value("${finflow.notification.recipient:ops@finflow.local}") String recipient,
                                        @Value("${finflow.notification.channel:WEBHOOK}") String channel,
                                        @Value("${finflow.kafka.consumer-group:notification-service}") String consumerGroup) {
        this.notifications = notifications;
        this.processedEvents = processedEvents;
        this.recipient = recipient;
        this.channel = NotificationChannel.valueOf(channel);
        this.consumerGroup = consumerGroup;
    }

    /**
     * @return the id of a newly created notification, or null when the event was a duplicate or a type this
     *         consumer does not handle
     */
    @Transactional
    public UUID handle(DomainEvent event) {
        Objects.requireNonNull(event, "event");
        if (!EventTypes.RECONCILIATION_EXCEPTION_OPENED.equals(event.eventType())) {
            return null;
        }
        if (processedEvents.existsById(event.eventId())) {
            return null;
        }
        if (notifications.findByEventId(event.eventId()).isPresent()) {
            return null;
        }

        ReconciliationExceptionOpenedPayload payload =
                DomainEventMapper.readPayload(event.payload(), ReconciliationExceptionOpenedPayload.class);
        Instant now = Instant.now();
        NotificationEntity notification = new NotificationEntity(
                UUID.randomUUID(),
                event.eventId(),
                event.eventType(),
                payload.exceptionId(),
                payload.transactionReference(),
                channel,
                recipient,
                subject(payload),
                body(payload),
                now);
        notifications.save(notification);
        processedEvents.save(new ProcessedEventEntity(
                event.eventId(), consumerGroup, event.eventType(), now));
        return notification.getId();
    }

    private static String subject(ReconciliationExceptionOpenedPayload payload) {
        return "Reconciliation exception: %s (%s)".formatted(payload.category(), payload.severity());
    }

    private static String body(ReconciliationExceptionOpenedPayload payload) {
        String body = """
                Batch %s reported %s for transaction %s.
                Severity: %s. Expected: %s. Settled: %s.
                Exception id: %s.
                """.formatted(
                payload.batchReference(),
                payload.category(),
                payload.transactionReference(),
                payload.severity(),
                amount(payload.expectedAmount()),
                amount(payload.actualAmount()),
                payload.exceptionId());
        return body.length() <= MAX_BODY_LENGTH ? body : body.substring(0, MAX_BODY_LENGTH);
    }

    private static String amount(BigDecimal value) {
        return value == null ? "not available" : value.toPlainString();
    }
}
