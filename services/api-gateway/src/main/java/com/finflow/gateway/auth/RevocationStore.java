package com.finflow.gateway.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Tracks revoked token ids in Redis. A token stays revoked only until its own expiry, so the list never grows
 * past the tokens that are still valid.
 *
 * <p>Only ids (the {@code jti} claim) are stored, never a token or a secret. Refresh and logout fail closed when
 * Redis cannot be reached, because silently skipping the write would make a rotated token reusable. The
 * per-request check is best effort: if Redis is down, a token is accepted until its short lifetime ends, which
 * keeps authentication available (the same choice as the rate limiter, ADR 0008 and ADR 0030).
 */
@Component
public class RevocationStore {

    private static final Logger log = LoggerFactory.getLogger(RevocationStore.class);

    private static final String KEY_PREFIX = "finflow:auth:revoked:";

    private final StringRedisTemplate template;

    public RevocationStore(StringRedisTemplate template) {
        this.template = template;
    }

    /**
     * Marks a token id as revoked. Returns {@code false} when it was already revoked, which makes refresh
     * rotation atomic: two callers racing with the same refresh token cannot both succeed.
     */
    public boolean revokeOnce(String tokenId, Instant expiresAt) {
        Duration ttl = remaining(expiresAt);
        if (ttl == null) {
            return false;
        }
        try {
            Boolean claimed = template.opsForValue().setIfAbsent(key(tokenId), "1", ttl);
            return Boolean.TRUE.equals(claimed);
        } catch (DataAccessException unavailable) {
            throw new RevocationStoreUnavailableException(unavailable);
        }
    }

    /** Marks a token id as revoked. Revoking the same id twice is allowed. */
    public void revoke(String tokenId, Instant expiresAt) {
        Duration ttl = remaining(expiresAt);
        if (ttl == null) {
            return;
        }
        try {
            template.opsForValue().set(key(tokenId), "1", ttl);
        } catch (DataAccessException unavailable) {
            throw new RevocationStoreUnavailableException(unavailable);
        }
    }

    /** Best-effort check used on the request path; a Redis outage is logged and does not block the request. */
    public boolean isRevoked(String tokenId) {
        try {
            return Boolean.TRUE.equals(template.hasKey(key(tokenId)));
        } catch (DataAccessException unavailable) {
            log.warn("Redis is unavailable, so token revocation is not checked: {}", unavailable.toString());
            return false;
        }
    }

    private static Duration remaining(Instant expiresAt) {
        if (expiresAt == null) {
            return null;
        }
        Duration ttl = Duration.between(Instant.now(), expiresAt);
        return ttl.isZero() || ttl.isNegative() ? null : ttl;
    }

    private static String key(String tokenId) {
        return KEY_PREFIX + tokenId;
    }
}
