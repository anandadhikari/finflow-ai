package com.finflow.notification.outbox;

import java.util.UUID;

/** One receipt event before the trace context and timestamp are attached. */
public record OutboxMessage(
        String topic,
        String partitionKey,
        UUID aggregateId,
        String eventType,
        Object payload
) {
}
