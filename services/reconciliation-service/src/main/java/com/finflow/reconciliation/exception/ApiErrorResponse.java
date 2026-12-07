package com.finflow.reconciliation.exception;

import java.time.Instant;
import java.util.List;

/** Error body returned by every failing endpoint so clients only parse one shape. */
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
