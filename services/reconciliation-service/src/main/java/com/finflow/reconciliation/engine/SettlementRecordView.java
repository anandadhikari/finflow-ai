package com.finflow.reconciliation.engine;

import com.finflow.reconciliation.entity.SettlementStatus;

import java.math.BigDecimal;
import java.util.UUID;

/** The fields a settlement record contributes to matching. */
public record SettlementRecordView(
        UUID settlementRecordId,
        String externalReference,
        String transactionReference,
        BigDecimal amount,
        String currency,
        SettlementStatus settlementStatus
) {
}
