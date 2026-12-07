package com.finflow.reconciliation.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Body of {@code POST /api/v1/reconciliation/run}. */
public record RunReconciliationRequest(

        @NotNull(message = "batchId is required")
        UUID batchId
) {
}
