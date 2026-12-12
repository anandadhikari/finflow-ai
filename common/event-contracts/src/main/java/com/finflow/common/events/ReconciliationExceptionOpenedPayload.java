package com.finflow.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payload of {@link EventTypes#RECONCILIATION_EXCEPTION_OPENED}: a settlement record did not match the internal
 * transaction, so an operator work item was opened.
 *
 * <p>The event carries the facts the matcher recorded; it never carries an AI interpretation or an operator
 * decision. Amounts travel as JSON strings so consumers parse them as {@code BigDecimal}.
 *
 * @param exceptionId        the work item now waiting for an operator
 * @param batchId            settlement batch that produced it
 * @param batchReference     human-readable batch reference
 * @param reconciliationResultId the result row that explains the non-match
 * @param transactionReference internal transaction reference (or the unmatched settlement reference)
 * @param category           match status name, e.g. {@code AMOUNT_MISMATCH}
 * @param severity           {@code LOW}, {@code MEDIUM} or {@code HIGH}
 * @param expectedAmount     amount held internally, null when the internal record is missing
 * @param actualAmount       amount reported by the settlement source, null when the record is missing
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReconciliationExceptionOpenedPayload(
        UUID exceptionId,
        UUID batchId,
        String batchReference,
        UUID reconciliationResultId,
        String transactionReference,
        String category,
        String severity,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal expectedAmount,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal actualAmount
) {
}
