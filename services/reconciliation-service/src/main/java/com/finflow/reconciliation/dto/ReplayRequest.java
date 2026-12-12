package com.finflow.reconciliation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record ReplayRequest(
        @Min(value = 1, message = "maxRecords must be at least 1")
        @Max(value = 1000, message = "maxRecords must be at most 1000")
        Integer maxRecords
) {
}
