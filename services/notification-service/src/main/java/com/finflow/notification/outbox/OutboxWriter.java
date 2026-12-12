package com.finflow.notification.outbox;

import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.TraceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Appends a receipt event in the caller's transaction, which must exist. */
@Component
public class OutboxWriter {

    private final OutboxEventRepository repository;

    public OutboxWriter(OutboxEventRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(OutboxMessage message, TraceContext trace, Instant occurredAt) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(occurredAt, "occurredAt");

        OutboxEventEntity row = new OutboxEventEntity(
                UUID.randomUUID(),
                message.topic(),
                message.partitionKey(),
                message.aggregateId(),
                message.eventType(),
                DomainEventMapper.toPayload(message.payload()),
                trace,
                occurredAt);
        repository.save(row);
        return row.getId();
    }
}
