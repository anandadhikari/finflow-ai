package com.finflow.security;

import io.jsonwebtoken.Jwts;

import java.security.interfaces.RSAPrivateKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Issues RS256 access tokens. Only the gateway mints tokens for people; the AI assistant mints the short-lived
 * {@code SERVICE} token it needs for one internal call and nothing else.
 *
 * <p>RS256 means the verifier needs only the public key, so a service that validates a token cannot mint one. With
 * the earlier HS256 scheme every service held the signing secret.
 */
public class JwtIssuer {

    private final SecurityProperties properties;
    private final RSAPrivateKey key;
    private final Clock clock;

    public JwtIssuer(SecurityProperties properties, Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.key = JwtKeys.privateKey(properties);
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
                .signWith(key, Jwts.SIG.RS256)
                .compact();
    }

    /** Token for one internal call, so the calling service never needs a person's credentials. */
    public String issueServiceToken(String serviceName) {
        return issue("service:" + serviceName, Set.of(FinflowRoles.SERVICE.name()));
    }
}
