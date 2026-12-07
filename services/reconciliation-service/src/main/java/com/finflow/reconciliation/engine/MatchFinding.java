package com.finflow.reconciliation.engine;

import com.finflow.reconciliation.entity.MatchStatus;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One decision of the matcher.
 *
 * @param settlementRecordId null when the finding is a settled transaction with no settlement record
 * @param expectedAmount     amount held internally, null when the internal record is missing
 * @param actualAmount       amount reported by the settlement source, null when the record is missing
 */
public record MatchFinding(
        MatchStatus status,
        UUID settlementRecordId,
        String transactionReference,
        String reason,
        BigDecimal expectedAmount,
        BigDecimal actualAmount
) {
}
