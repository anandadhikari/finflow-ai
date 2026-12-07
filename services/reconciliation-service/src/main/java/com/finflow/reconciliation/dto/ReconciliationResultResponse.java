package com.finflow.reconciliation.dto;

import com.finflow.reconciliation.entity.MatchStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One matching decision.
 *
 * @param settlementRecordId null for a settled transaction that has no settlement record
 * @param expectedAmount     internal amount, null when no internal transaction was found
 * @param actualAmount       settled amount, null when no settlement record exists
 */
public record ReconciliationResultResponse(
        UUID id,
        String transactionReference,
        UUID settlementRecordId,
        MatchStatus matchStatus,
        String mismatchReason,
        BigDecimal expectedAmount,
        BigDecimal actualAmount,
        Instant createdAt
) {
}
