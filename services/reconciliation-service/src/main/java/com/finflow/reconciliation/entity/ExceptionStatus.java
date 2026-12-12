package com.finflow.reconciliation.entity;

/** Workflow state of a reconciliation exception. `RESOLVED` and `IGNORED` are terminal until an explicit reopen. */
public enum ExceptionStatus {
    OPEN,
    RESOLVED,
    IGNORED
}
