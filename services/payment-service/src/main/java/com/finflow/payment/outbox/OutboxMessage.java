package com.finflow.payment.outbox;

import java.util.UUID;

/**
 * Everything needed to publish one domain event, before the trace context and time are attached.
 *
 * @param topic        Kafka topic the event belongs to
 * @param partitionKey Kafka record key; payment events use the transaction id so one transaction's
 *                     events stay ordered
 * @param aggregateId  aggregate that changed (the payment)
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
