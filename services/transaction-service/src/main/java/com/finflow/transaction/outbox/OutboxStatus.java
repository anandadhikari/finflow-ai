package com.finflow.transaction.outbox;

/**
 * Lifecycle of an outbox row. {@code PENDING} rows are retried by the publisher until Kafka accepts
 * them; a row is never deleted, so the table doubles as the aggregate's event history.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED
}
