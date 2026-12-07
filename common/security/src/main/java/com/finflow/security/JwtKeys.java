package com.finflow.security;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Turns the configured secret into the HS256 key, refusing a key that is too short to be safe. */
final class JwtKeys {

    static final int MINIMUM_SECRET_BYTES = 32;

    private JwtKeys() {
    }

    static SecretKey hmacKey(SecurityProperties properties) {
        String secret = Objects.requireNonNull(properties.secret(), "finflow.security.secret");
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MINIMUM_SECRET_BYTES) {
            throw new IllegalStateException(
                    "finflow.security.secret must be at least %d bytes; set JWT_SECRET"
                            .formatted(MINIMUM_SECRET_BYTES));
        }
        if (properties.issuer() == null || properties.issuer().isBlank()) {
            throw new IllegalStateException("finflow.security.issuer must be set; set JWT_ISSUER");
        }
        if (properties.ttl() == null || properties.ttl().isZero() || properties.ttl().isNegative()) {
            throw new IllegalStateException("finflow.security.ttl must be positive; set JWT_TTL");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }
}
