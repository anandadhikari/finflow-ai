package com.finflow.reconciliation.entity;

/**
 * Lifecycle of an ingested settlement batch.
 *
 * <p>Ingestion stores records as {@code RECEIVED}; the reconciliation run moves the batch to
 * {@code COMPLETED} in the same transaction as its results, so a half-reconciled batch cannot exist.
 */
public enum BatchStatus {
    RECEIVED,
    COMPLETED
}
