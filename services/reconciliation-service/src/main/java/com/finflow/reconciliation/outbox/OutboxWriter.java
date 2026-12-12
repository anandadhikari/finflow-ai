package com.finflow.reconciliation.outbox;

import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.TraceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Appends an event to the outbox inside the caller's transaction.
 *
 * <p>{@link Propagation#MANDATORY} makes a call without an active transaction fail loudly instead of committing
 * an event for a reconciliation change that never happened (AGENTS.md rule 5).
 */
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
