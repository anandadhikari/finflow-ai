package com.finflow.transaction.service;

import com.finflow.common.events.TraceContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * The trace context to store with an outbox row: the one of the request that caused the write when there is
 * one, or a new one when the write happens without an active trace (a scheduled job or a test).
 *
 * <p>Storing the request trace here is what lets one trace run from the HTTP call, through the outbox publisher,
 * into the consumer. Before this class the writer always stored a random trace, so the Kafka span was the start of
 * a second, unrelated trace.
 */
@Component
public class TraceProvider {

    private final Tracer tracer;

    public TraceProvider(ObjectProvider<Tracer> tracers) {
        this.tracer = tracers.getIfAvailable(() -> Tracer.NOOP);
    }

    public TraceContext current() {
        Span span = tracer.currentSpan();
        if (span != null) {
            io.micrometer.tracing.TraceContext context = span.context();
            if (context != null && context.traceId() != null && context.spanId() != null) {
                return new TraceContext(context.traceId(), context.spanId());
            }
        }
        return TraceContext.random();
    }
}
