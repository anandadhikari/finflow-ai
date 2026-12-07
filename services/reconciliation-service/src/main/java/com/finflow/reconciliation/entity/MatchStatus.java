package com.finflow.reconciliation.entity;

/**
 * Deterministic outcome of matching one settlement record, or of looking for a settlement record that
 * never arrived.
 *
 * <p>Everything except {@link #MATCHED} becomes a {@code reconciliation_exception}. A currency
 * difference is reported as {@link #AMOUNT_MISMATCH} because the money is not comparable either way.
 */
public enum MatchStatus {

    /** Reference, amount, currency and both statuses agree. */
    MATCHED,

    /** The transaction exists but the settled amount or currency differs. */
    AMOUNT_MISMATCH,

    /** No internal transaction carries the settlement's transaction reference. */
    MISSING_INTERNAL,

    /** The internal transaction is settled but the batch has no record for it. */
    MISSING_IN_SETTLEMENT,

    /** The same transaction reference appears more than once in the batch. */
    DUPLICATE_SETTLEMENT,

    /** The internal transaction exists but is not in a settled state yet. */
    PENDING_TRANSACTION,

    /** The settlement source itself reports the record as still pending. */
    PENDING_SETTLEMENT
}
