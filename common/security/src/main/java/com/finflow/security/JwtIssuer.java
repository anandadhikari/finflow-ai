package com.finflow.security;

import io.jsonwebtoken.Jwts;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Issues HS256 access tokens. Only the gateway mints tokens for people; a service mints the short-lived
 * {@code SERVICE} token it needs for an internal call and nothing else.
 */
public class JwtIssuer {

    private final SecurityProperties properties;
    private final SecretKey key;
    private final Clock clock;

    public JwtIssuer(SecurityProperties properties, Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.key = JwtKeys.hmacKey(properties);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public String issue(String subject, Set<String> roles) {
        Objects.requireNonNull(subject, "subject");
        if (subject.isBlank()) {
            throw new IllegalArgumentException("subject must not be blank");
        }
        if (roles == null || roles.isEmpty()) {
            throw new IllegalArgumentException("a token needs at least one role");
        }
        Instant issuedAt = Instant.now(clock);
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(properties.issuer())
                .subject(subject)
                .claim("roles", List.copyOf(new LinkedHashSet<>(roles)))
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(issuedAt.plus(properties.ttl())))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /** Token for one internal call, so the calling service never needs a person's credentials. */
    public String issueServiceToken(String serviceName) {
        return issue("service:" + serviceName, Set.of(FinflowRoles.SERVICE.name()));
    }
}
