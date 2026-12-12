package com.finflow.reconciliation.dto;

import jakarta.validation.constraints.Size;

/**
 * Body of {@code PATCH /api/v1/reconciliation/exceptions/{id}/assignment}. A null or blank value unassigns.
 */
public record AssignExceptionRequest(
        @Size(max = 100, message = "assignedTo must be at most 100 characters")
        String assignedTo
) {
}
