package com.finflow.observability;

import com.finflow.common.events.TraceContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;

/**
 * Reads the trace of the current request for storage in an outbox row.
 *
 * <p>Every producer keeps a trace context in the row so the publisher can continue the same trace into Kafka. When
 * the write has no active span (a scheduled job, a test) a new trace is started instead, because the event still
 * needs a valid context.
 */
public final class TraceContexts {

    private TraceContexts() {
    }

    public static TraceContext currentOrDefault(Tracer tracer) {
        if (tracer != null) {
            Span span = tracer.currentSpan();
            if (span != null) {
                io.micrometer.tracing.TraceContext context = span.context();
                if (context != null && context.traceId() != null && context.spanId() != null) {
                    return new TraceContext(context.traceId(), context.spanId());
                }
            }
        }
        return TraceContext.random();
    }
}
