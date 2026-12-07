package com.finflow.payment.outbox;

/** Lifecycle of an outbox row. {@code PENDING} rows are retried until Kafka accepts them. */
public enum OutboxStatus {
    PENDING,
    PUBLISHED
}
