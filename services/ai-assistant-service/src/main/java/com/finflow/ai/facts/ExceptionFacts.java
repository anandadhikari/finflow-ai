package com.finflow.ai.facts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Verified facts about one exception, read from the Reconciliation Service API. This is the only financial
 * input the model is allowed to reason about (AGENTS.md rule 1); nothing here is generated.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExceptionFacts(
        UUID id,
        UUID batchId,
        String transactionReference,
        String matchStatus,
        BigDecimal expectedAmount,
        BigDecimal actualAmount,
        String mismatchReason,
        String severity,
        String category,
        String status,
        Instant createdAt,
        Instant resolvedAt
) {
}
