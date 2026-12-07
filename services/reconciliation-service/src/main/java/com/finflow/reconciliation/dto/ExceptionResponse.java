package com.finflow.reconciliation.dto;

import com.finflow.reconciliation.entity.ExceptionSeverity;
import com.finflow.reconciliation.entity.ExceptionStatus;
import com.finflow.reconciliation.entity.MatchStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One exception work item.
 *
 * @param batchId              batch whose run raised it
 * @param transactionReference reference the finding is about
 * @param matchStatus          the finding that raised it
 * @param expectedAmount       internal amount, null when no internal transaction was found
 * @param actualAmount         settled amount, null when no settlement record exists
 * @param resolvedBy           operator id recorded at resolution, null while the exception is open
 */
public record ExceptionResponse(
        UUID id,
        UUID batchId,
        UUID reconciliationResultId,
        String transactionReference,
        MatchStatus matchStatus,
        BigDecimal expectedAmount,
        BigDecimal actualAmount,
        String mismatchReason,
        ExceptionSeverity severity,
        String category,
        ExceptionStatus status,
        String assignedTo,
        String resolutionNotes,
        String resolvedBy,
        Instant createdAt,
        Instant resolvedAt
) {
}
