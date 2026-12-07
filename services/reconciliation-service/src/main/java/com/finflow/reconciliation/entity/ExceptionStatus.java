package com.finflow.reconciliation.entity;

/** Workflow state of a reconciliation exception. Resolution APIs arrive with Milestone 6. */
public enum ExceptionStatus {
    OPEN,
    RESOLVED,
    IGNORED
}
