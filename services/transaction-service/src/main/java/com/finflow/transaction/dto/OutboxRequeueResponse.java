package com.finflow.transaction.dto;

/** Outcome of a manual outbox requeue. Every requested id is counted exactly once. */
public record OutboxRequeueResponse(
        int requested,
        int requeued,
        int notFailed,
        int notFound
) {
}
