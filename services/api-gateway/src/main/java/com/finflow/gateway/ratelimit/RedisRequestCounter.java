package com.finflow.gateway.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Counts requests per caller in Redis.
 *
 * <p>INCR and the window's expiry are one script so a crash between them cannot leave a counter without a
 * TTL, which would lock a caller out forever. When Redis cannot answer the counter reports {@code 0}:
 * rate limiting is a protective measure, not a dependency of authentication, so the gateway keeps working.
 */
@Component
public class RedisRequestCounter {

    private static final Logger log = LoggerFactory.getLogger(RedisRequestCounter.class);

    private static final RedisScript<Long> INCREMENT_AND_EXPIRE = new DefaultRedisScript<>(
            """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """,
            Long.class);

    private final StringRedisTemplate template;

    public RedisRequestCounter(StringRedisTemplate template) {
        this.template = template;
    }

    /**
     * Counts one request for {@code key} and returns the count in the current window, or {@code 0} when Redis
     * is unavailable.
     */
    public long increment(String key, Duration window) {
        try {
            Long count = template.execute(INCREMENT_AND_EXPIRE, List.of(key), String.valueOf(window.toMillis()));
            return count == null ? 0 : count;
        } catch (DataAccessException unavailable) {
            log.warn("Redis is unavailable, so the rate limit is not applied: {}", unavailable.toString());
            return 0;
        }
    }
}
