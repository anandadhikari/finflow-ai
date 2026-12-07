package com.finflow.reconciliation.service;

import com.finflow.reconciliation.entity.SettlementStatus;

import java.math.BigDecimal;

/**
 * One validated line of a settlement file.
 *
 * @param lineNumber 1-based line in the uploaded file, kept for error messages
 */
public record ParsedSettlementRecord(
        String externalReference,
        String transactionReference,
        BigDecimal amount,
        String currency,
        SettlementStatus settlementStatus,
        int lineNumber
) {
}
