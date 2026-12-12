package com.finflow.reconciliation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of {@code PATCH /api/v1/reconciliation/exceptions/{id}/ignore}. */
public record IgnoreExceptionRequest(

        @NotBlank(message = "resolutionNotes is required")
        @Size(max = 1000, message = "resolutionNotes must be at most 1000 characters")
        String resolutionNotes
) {
}
