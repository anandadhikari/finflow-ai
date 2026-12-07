package com.finflow.reconciliation.service;

import com.finflow.reconciliation.dto.SettlementBatchResponse;

/** Outcome of an upload: {@code created} is false when the same file had already been ingested. */
public record BatchCreationResult(SettlementBatchResponse batch, boolean created) {
}
