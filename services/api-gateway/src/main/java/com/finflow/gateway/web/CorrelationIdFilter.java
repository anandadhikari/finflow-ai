package com.finflow.gateway.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Gives every request one correlation id for logs and downstream calls.
 *
 * <p>An id sent by the caller is reused (so a client can follow its own request); otherwise one is generated.
 * The id is put in the response header, in the MDC for logs, and—through the wrapped request—in the headers the
 * gateway forwards to the backend, so the same value appears at every hop. It is not a security boundary: it is
 * bounded in length and never trusted for authorization.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    /** Keeps a hostile caller from writing an unbounded value into every log line and header. */
    private static final int MAX_LENGTH = 128;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String correlationId = resolve(request.getHeader(HEADER));
        MDC.put(MDC_KEY, correlationId);
        response.setHeader(HEADER, correlationId);
        try {
            chain.doFilter(new CorrelationIdRequest(request, correlationId), response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private static String resolve(String provided) {
        if (provided == null || provided.isBlank() || provided.length() > MAX_LENGTH) {
            return UUID.randomUUID().toString();
        }
        return provided;
    }

    /** Exposes the correlation id to the code (and the proxy) that reads forwarded headers. */
    private static final class CorrelationIdRequest extends HttpServletRequestWrapper {

        private final String correlationId;

        private CorrelationIdRequest(HttpServletRequest request, String correlationId) {
            super(request);
            this.correlationId = correlationId;
        }

        @Override
        public String getHeader(String name) {
            if (HEADER.equalsIgnoreCase(name)) {
                return correlationId;
            }
            return super.getHeader(name);
        }

        @Override
        public java.util.Enumeration<String> getHeaders(String name) {
            if (HEADER.equalsIgnoreCase(name)) {
                return Collections.enumeration(List.of(correlationId));
            }
            return super.getHeaders(name);
        }

        @Override
        public java.util.Enumeration<String> getHeaderNames() {
            Set<String> names = new LinkedHashSet<>(Collections.list(super.getHeaderNames()));
            names.add(HEADER);
            return Collections.enumeration(names);
        }
    }
}
