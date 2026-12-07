package com.finflow.reconciliation.entity;

import java.util.List;

/** How urgently an operator has to look at an exception. */
public enum ExceptionSeverity {
    LOW,
    MEDIUM,
    HIGH;

    /** Severity of the exception created for a match status. */
    public static ExceptionSeverity forMatchStatus(MatchStatus status) {
        return switch (status) {
            case MATCHED -> throw new IllegalArgumentException("A matched result creates no exception");
            case AMOUNT_MISMATCH, MISSING_INTERNAL -> HIGH;
            case MISSING_IN_SETTLEMENT, DUPLICATE_SETTLEMENT -> MEDIUM;
            case PENDING_TRANSACTION, PENDING_SETTLEMENT -> LOW;
        };
    }

    public static List<MatchStatus> categories() {
        return List.of(MatchStatus.values());
    }
}
