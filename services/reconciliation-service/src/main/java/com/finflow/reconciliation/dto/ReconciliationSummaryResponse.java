package com.finflow.reconciliation.dto;

import com.finflow.reconciliation.entity.BatchStatus;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Outcome of a reconciliation run.
 *
 * @param totalRecords      settlement records in the batch
 * @param matchedRecords    records whose result is {@code MATCHED}
 * @param unmatchedRecords  the rest of the settlement records
 * @param exceptionsCreated exceptions raised by this run (zero when the batch was already completed)
 * @param findingsByStatus  count of results per match status, including findings without a record
 */
public record ReconciliationSummaryResponse(
        UUID batchId,
        String batchReference,
        BatchStatus status,
        int totalRecords,
        int matchedRecords,
        int unmatchedRecords,
        long exceptionsCreated,
        Map<String, Long> findingsByStatus,
        Instant completedAt
) {
}
