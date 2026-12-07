package com.finflow.gateway.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Fixed-window rate limit applied by the gateway.
 *
 * <p>The limit is per caller and per minute. Redis holds only the counter for the current window: it is
 * short-lived coordination, never a source of truth, and losing it costs at most one minute of enforcement.
 *
 * @param enabled          whether the limit is applied at all
 * @param requestsPerMinute requests allowed for one caller in one minute
 * @param keyPrefix        Redis key prefix, so several environments can share a Redis instance
 */
@ConfigurationProperties("finflow.gateway.rate-limit")
public record RateLimitProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("60") int requestsPerMinute,
        @DefaultValue("finflow:rate-limit:") String keyPrefix
) {

    public RateLimitProperties {
        if (requestsPerMinute < 1) {
            throw new IllegalArgumentException("requestsPerMinute must be at least 1");
        }
        if (keyPrefix == null || keyPrefix.isBlank()) {
            throw new IllegalArgumentException("keyPrefix must not be blank");
        }
    }
}
