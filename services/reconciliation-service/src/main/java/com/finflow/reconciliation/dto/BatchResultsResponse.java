package com.finflow.reconciliation.dto;

import java.util.Map;

/**
 * {@code GET /api/v1/reconciliation/batches/{id}}: batch header, how many results of each kind, and one
 * page of results.
 */
public record BatchResultsResponse(
        SettlementBatchResponse batch,
        Map<String, Long> findingsByStatus,
        PageResponse<ReconciliationResultResponse> results
) {
}
