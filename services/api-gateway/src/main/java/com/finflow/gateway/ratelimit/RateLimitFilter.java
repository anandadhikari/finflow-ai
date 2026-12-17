package com.finflow.gateway.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.gateway.exception.ApiErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Applies {@link RateLimitProperties} to every request except health, API documentation and CORS preflight.
 *
 * <p>Runs after the security filter chain, so the caller is the authenticated subject where there is one and
 * the remote address otherwise. A rejected request keeps the API's single error shape and says when to retry.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final String TOO_MANY_REQUESTS = "Rate limit exceeded; retry after %d seconds"
            .formatted(WINDOW.toSeconds());

    private final RedisRequestCounter counter;
    private final RateLimitProperties properties;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(RedisRequestCounter counter, RateLimitProperties properties, ObjectMapper objectMapper) {
        this.counter = counter;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // A browser preflight is not API work; counting it would let OPTIONS eat the caller's minute budget.
        if (CorsUtils.isPreFlightRequest(request) || !properties.enabled() || isExcluded(request)) {
            chain.doFilter(request, response);
            return;
        }

        String caller = caller(request);
        long count = counter.increment(properties.keyPrefix() + caller, WINDOW);
        if (count > properties.requestsPerMinute()) {
            log.warn("Rate limit exceeded for {} on {}", caller, request.getRequestURI());
            writeTooManyRequests(response, request);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isExcluded(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/actuator") || path.startsWith("/v3/api-docs") || path.startsWith("/swagger-ui");
    }

    private static String caller(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            return "user:" + authentication.getName();
        }
        return "ip:" + request.getRemoteAddr();
    }

    private void writeTooManyRequests(HttpServletResponse response, HttpServletRequest request) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(WINDOW.toSeconds()));
        objectMapper.writeValue(response.getOutputStream(), new ApiErrorResponse(
                Instant.now(),
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                TOO_MANY_REQUESTS,
                request.getRequestURI(),
                List.of()));
    }
}
