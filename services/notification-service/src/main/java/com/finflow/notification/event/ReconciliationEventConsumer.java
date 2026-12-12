package com.finflow.notification.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.KafkaTopics;
import com.finflow.notification.service.NotificationDeliveryService;
import com.finflow.notification.service.NotificationIngestionService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Consumes {@code reconciliation-events} in group {@code notification-service}. Bounded retries then
 * {@code reconciliation-events.DLT}; unreadable JSON goes straight to the DLT.
 *
 * <p>The notification row and the processed-event marker commit before delivery is attempted, so a redelivery
 * cannot create a second notification and a failed delivery is retried from the stored row.
 */
@Component
public class ReconciliationEventConsumer {

    private final NotificationIngestionService ingestion;
    private final NotificationDeliveryService deliveryService;

    public ReconciliationEventConsumer(NotificationIngestionService ingestion,
                                       NotificationDeliveryService deliveryService) {
        this.ingestion = ingestion;
        this.deliveryService = deliveryService;
    }

    @KafkaListener(topics = KafkaTopics.RECONCILIATION_EVENTS, groupId = "${finflow.kafka.consumer-group}")
    public void onReconciliationEvent(String message) {
        DomainEvent event = parse(message);
        UUID notificationId = ingestion.handle(event);
        if (notificationId != null) {
            deliveryService.deliver(notificationId);
        }
    }

    private static DomainEvent parse(String message) {
        try {
            return DomainEventMapper.read(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unreadable reconciliation event", exception);
        }
    }
}
