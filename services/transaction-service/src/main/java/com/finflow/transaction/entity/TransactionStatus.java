package com.finflow.transaction.entity;

/**
 * Transaction lifecycle from {@code AGENTS.md}.
 *
 * <pre>CREATED → PROCESSING → SUCCESS | FAILED</pre>
 *
 * {@link #CANCELLED} is reached only from {@code CREATED}. The payment saga drives the later states.
 */
public enum TransactionStatus {
    CREATED,
    PROCESSING,
    SUCCESS,
    FAILED,
    CANCELLED;

    /**
     * Whether this state may move to {@code target}.
     *
     * <p>{@code CREATED → SUCCESS|FAILED} is allowed on purpose: the transaction-created event and the
     * payment outcome travel on different topics, so a very fast payment can report its result before
     * the intermediate {@code PROCESSING} event is applied. Terminal states never move.
     */
    public boolean canTransitionTo(TransactionStatus target) {
        if (target == null) {
            return false;
        }
        return switch (this) {
            case CREATED -> target == PROCESSING || target == SUCCESS || target == FAILED
                    || target == CANCELLED;
            case PROCESSING -> target == SUCCESS || target == FAILED;
            case SUCCESS, FAILED, CANCELLED -> false;
        };
    }
}
