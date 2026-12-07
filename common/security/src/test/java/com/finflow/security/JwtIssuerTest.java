package com.finflow.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Clock;
import java.time.Duration;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtIssuerTest {

    private static final String SECRET = "finflow-test-secret-that-is-long-enough-32";

    private final FinflowSecurityConfiguration configuration = new FinflowSecurityConfiguration();

    @Test
    void issuesATokenTheSharedDecoderAccepts() {
        SecurityProperties properties = properties("finflow-test", Duration.ofHours(1), SECRET);
        JwtIssuer issuer = configuration.jwtIssuer(properties, Clock.systemUTC());
        JwtDecoder decoder = configuration.jwtDecoder(properties);

        Jwt jwt = decoder.decode(issuer.issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name())));

        assertEquals("ops.alice", jwt.getSubject());
        assertEquals("finflow-test", jwt.getClaimAsString("iss"));
        assertEquals(java.util.List.of("OPERATOR"), jwt.getClaimAsStringList("roles"));
        assertTrue(jwt.getExpiresAt().isAfter(jwt.getIssuedAt()));
    }

    @Test
    void mapsRolesToAuthorities() {
        SecurityProperties properties = properties("finflow-test", Duration.ofHours(1), SECRET);
        JwtIssuer issuer = configuration.jwtIssuer(properties, Clock.systemUTC());
        Jwt jwt = configuration.jwtDecoder(properties)
                .decode(issuer.issue("service:payment-service", Set.of(FinflowRoles.SERVICE.name())));

        Authentication authentication = configuration.jwtAuthenticationConverter().convert(jwt);

        assertTrue(authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_SERVICE")));
        assertTrue(authentication.getAuthorities().stream()
                .noneMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN")));
    }

    @Test
    void rejectsATokenSignedWithAnotherSecret() {
        SecurityProperties issuing = properties("finflow-test", Duration.ofHours(1), SECRET);
        SecurityProperties verifying = properties("finflow-test", Duration.ofHours(1),
                "another-secret-that-is-also-long-enough-123");

        String token = configuration.jwtIssuer(issuing, Clock.systemUTC())
                .issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));

        assertThrows(JwtException.class, () -> configuration.jwtDecoder(verifying).decode(token));
    }

    @Test
    void rejectsATokenFromAnotherIssuer() {
        SecurityProperties issuing = properties("someone-else", Duration.ofHours(1), SECRET);
        SecurityProperties verifying = properties("finflow-test", Duration.ofHours(1), SECRET);

        String token = configuration.jwtIssuer(issuing, Clock.systemUTC())
                .issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));

        assertThrows(JwtException.class, () -> configuration.jwtDecoder(verifying).decode(token));
    }

    @Test
    void rejectsAnExpiredToken() {
        SecurityProperties properties = properties("finflow-test", Duration.ofHours(1), SECRET);
        JwtDecoder decoder = configuration.jwtDecoder(properties);

        // Built by hand because the issuer refuses a non-positive lifetime.
        String expired = io.jsonwebtoken.Jwts.builder()
                .issuer("finflow-test")
                .subject("ops.alice")
                .claim("roles", java.util.List.of(FinflowRoles.OPERATOR.name()))
                .issuedAt(java.util.Date.from(java.time.Instant.now().minusSeconds(120)))
                .expiration(java.util.Date.from(java.time.Instant.now().minusSeconds(60)))
                .signWith(JwtKeys.hmacKey(properties), io.jsonwebtoken.Jwts.SIG.HS256)
                .compact();

        assertThrows(JwtException.class, () -> decoder.decode(expired));
    }

    @Test
    void refusesAWeakSecret() {
        SecurityProperties properties = properties("finflow-test", Duration.ofHours(1), "too-short");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> configuration.jwtIssuer(properties, Clock.systemUTC()));

        assertTrue(failure.getMessage().contains("JWT_SECRET"));
    }

    @Test
    void refusesATokenWithoutRoles() {
        SecurityProperties properties = properties("finflow-test", Duration.ofHours(1), SECRET);
        JwtIssuer issuer = configuration.jwtIssuer(properties, Clock.systemUTC());

        assertThrows(IllegalArgumentException.class, () -> issuer.issue("ops.alice", Set.of()));
    }

    private static SecurityProperties properties(String issuer, Duration ttl, String secret) {
        return new SecurityProperties(issuer, ttl, secret);
    }
}
