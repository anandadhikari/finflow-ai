package com.finflow.reconciliation.outbox;

/**
 * Lifecycle of an outbox row. {@code PENDING} rows are retried until Kafka accepts them or the attempt budget is
 * spent. {@code FAILED} is terminal and observable through {@code finflow.outbox.failed} and an ERROR log.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
