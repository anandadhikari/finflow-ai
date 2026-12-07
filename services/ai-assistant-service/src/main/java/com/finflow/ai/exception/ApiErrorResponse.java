package com.finflow.ai.exception;

import java.time.Instant;
import java.util.List;

/** Same error shape as every other FinFlow service. */
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        List<FieldViolation> fieldErrors
) {

    public record FieldViolation(String field, String message) {
    }
}
