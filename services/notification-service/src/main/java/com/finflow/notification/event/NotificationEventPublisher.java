package com.finflow.notification.event;

import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.NotificationReceiptPayload;
import com.finflow.notification.entity.NotificationEntity;
import com.finflow.notification.outbox.OutboxMessage;
import com.finflow.notification.outbox.OutboxWriter;
import com.finflow.observability.TraceContexts;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Publishes the terminal delivery outcome of one notification. */
@Component
public class NotificationEventPublisher {

    private final OutboxWriter outboxWriter;
    private final Tracer tracer;

    public NotificationEventPublisher(OutboxWriter outboxWriter, ObjectProvider<Tracer> tracers) {
        this.outboxWriter = outboxWriter;
        this.tracer = tracers.getIfAvailable(() -> Tracer.NOOP);
    }

    public void sent(NotificationEntity notification, Instant occurredAt) {
        append(EventTypes.NOTIFICATION_SENT, notification, occurredAt, occurredAt, null);
    }

    public void failed(NotificationEntity notification, Instant occurredAt) {
        append(EventTypes.NOTIFICATION_DELIVERY_FAILED, notification, occurredAt, null,
                notification.getLastError());
    }

    private void append(String eventType,
                        NotificationEntity notification,
                        Instant occurredAt,
                        Instant deliveredAt,
                        String failureReason) {
        outboxWriter.append(
                new OutboxMessage(
                        KafkaTopics.NOTIFICATION_EVENTS,
                        notification.getId().toString(),
                        notification.getId(),
                        eventType,
                        new NotificationReceiptPayload(
                                notification.getId(),
                                notification.getEventId(),
                                notification.getChannel().name(),
                                notification.getRecipient(),
                                notification.getStatus().name(),
                                notification.getAttempts(),
                                deliveredAt,
                                failureReason)),
                TraceContexts.currentOrDefault(tracer),
                occurredAt);
    }
}
