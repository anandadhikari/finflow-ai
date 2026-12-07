package com.finflow.transaction.outbox;

import java.util.UUID;

/**
 * Everything needed to publish one domain event, before the trace context and time are attached.
 *
 * @param topic        Kafka topic the event belongs to
 * @param partitionKey Kafka record key; events sharing it are ordered within a partition
 * @param aggregateId  aggregate that changed, used for the event history
 * @param eventType    stable event type name
 * @param payload      event body
 */
public record OutboxMessage(
        String topic,
        String partitionKey,
        UUID aggregateId,
        String eventType,
        Object payload
) {
}
