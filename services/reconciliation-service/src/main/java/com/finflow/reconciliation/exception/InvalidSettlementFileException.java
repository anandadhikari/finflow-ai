package com.finflow.reconciliation.exception;

import java.util.List;

/**
 * Raised when a settlement file cannot be ingested. Ingestion is all-or-nothing: a file with one bad row
 * is rejected instead of storing a partial batch that would reconcile against incomplete data.
 */
public class InvalidSettlementFileException extends RuntimeException {

    private final List<String> problems;

    public InvalidSettlementFileException(List<String> problems) {
        super("Settlement file is invalid");
        this.problems = List.copyOf(problems);
    }

    public List<String> getProblems() {
        return problems;
    }
}
