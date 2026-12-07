package com.finflow.reconciliation.dto;

import com.finflow.reconciliation.entity.BatchStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One ingested settlement file and the counts of its last reconciliation run. */
public record SettlementBatchResponse(
        UUID id,
        String batchReference,
        String source,
        LocalDate businessDate,
        String fileChecksum,
        int totalRecords,
        int matchedRecords,
        int unmatchedRecords,
        BatchStatus status,
        Instant createdAt,
        Instant completedAt
) {
}
