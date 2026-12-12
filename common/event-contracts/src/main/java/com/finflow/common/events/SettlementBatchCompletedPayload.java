package com.finflow.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Payload of {@link EventTypes#SETTLEMENT_BATCH_COMPLETED}: the outcome of one reconciliation run.
 *
 * <p>Exceptions are also published individually as {@link EventTypes#RECONCILIATION_EXCEPTION_OPENED}; this
 * event exists so a consumer that only needs match counts does not have to read the batch API.
 *
 * @param exceptionsOpened exceptions raised by this run, zero when the batch was already completed
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SettlementBatchCompletedPayload(
        UUID batchId,
        String batchReference,
        String source,
        LocalDate businessDate,
        int totalRecords,
        int matchedRecords,
        int unmatchedRecords,
        int exceptionsOpened
) {
}
