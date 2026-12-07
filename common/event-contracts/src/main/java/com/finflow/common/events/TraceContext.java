package com.finflow.common.events;

import java.util.UUID;

/**
 * W3C-style trace identifiers carried on every FinFlow event so a payment can be followed across services.
 *
 * @param traceId trace id, never blank
 * @param spanId  span id of the publisher, never blank
 */
public record TraceContext(String traceId, String spanId) {

    public TraceContext {
        if (traceId == null || traceId.isBlank()) {
            throw new IllegalArgumentException("traceId must not be blank");
        }
        if (spanId == null || spanId.isBlank()) {
            throw new IllegalArgumentException("spanId must not be blank");
        }
    }

    /**
     * Creates a new trace context in 32-hex trace id / 16-hex span id form.
     *
     * <p>Until OpenTelemetry is wired in, services use this to start a trace for the work they own.
     * The values are carried unchanged through Kafka, so one transaction can be followed across
     * services today and replaced by real spans later without changing the event contract.
     */
    public static TraceContext random() {
        String hex = UUID.randomUUID().toString().replace("-", "");
        return new TraceContext(hex, hex.substring(0, 16));
    }
}
