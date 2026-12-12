package com.finflow.notification.outbox;

/** Lifecycle of a notification receipt event. */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
