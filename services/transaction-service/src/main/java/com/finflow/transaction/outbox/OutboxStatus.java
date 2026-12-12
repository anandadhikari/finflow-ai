package com.finflow.transaction.outbox;

/**
 * Lifecycle of an outbox row. {@code PENDING} rows are retried by the publisher until Kafka accepts them or the
 * attempt budget is spent; a row is never deleted, so the table doubles as the aggregate's event history.
 * {@code FAILED} is terminal: the publisher stops polling it, increments {@code finflow.outbox.failed} and logs
 * it at ERROR so an operator can investigate and requeue it.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
