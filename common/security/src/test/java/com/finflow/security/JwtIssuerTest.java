package com.finflow.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtIssuerTest {

    private static final String ISSUER = "finflow-test";

    private final FinflowSecurityConfiguration configuration = new FinflowSecurityConfiguration();

    @TempDir
    Path keys;

    @Test
    void issuesATokenThePublicKeyAccepts() throws IOException {
        SecurityProperties properties = properties(keys);

        Jwt jwt = configuration.jwtDecoder(properties)
                .decode(configuration.jwtIssuer(properties, Clock.systemUTC())
                        .issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name())));

        assertEquals("ops.alice", jwt.getSubject());
        assertEquals(ISSUER, jwt.getClaimAsString("iss"));
        assertEquals(List.of("OPERATOR"), jwt.getClaimAsStringList("roles"));
        assertTrue(jwt.getExpiresAt().isAfter(jwt.getIssuedAt()));
    }

    @Test
    void signsWithRs256() throws IOException {
        SecurityProperties properties = properties(keys);

        String token = configuration.jwtIssuer(properties, Clock.systemUTC())
                .issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));

        String header = new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
        assertTrue(header.contains("\"alg\":\"RS256\""), "the token must name RS256, not a shared-key algorithm");
    }

    @Test
    void mapsRolesToAuthorities() throws IOException {
        SecurityProperties properties = properties(keys);
        Jwt jwt = configuration.jwtDecoder(properties)
                .decode(configuration.jwtIssuer(properties, Clock.systemUTC())
                        .issueServiceToken("payment-service"));

        Authentication authentication = configuration.jwtAuthenticationConverter().convert(jwt);

        assertTrue(authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_SERVICE")));
        assertTrue(authentication.getAuthorities().stream()
                .noneMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN")));
    }

    @Test
    void rejectsATokenSignedWithAnotherKeyPair() throws IOException {
        Path issuingKeys = Files.createDirectories(keys.resolve("issuing"));
        Path verifyingKeys = Files.createDirectories(keys.resolve("verifying"));

        String token = configuration.jwtIssuer(properties(issuingKeys), Clock.systemUTC())
                .issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));

        assertThrows(JwtException.class,
                () -> configuration.jwtDecoder(properties(verifyingKeys)).decode(token));
    }

    @Test
    void rejectsATokenFromAnotherIssuer() throws IOException {
        KeyPaths paths = writePair(keys);
        SecurityProperties issuing = new SecurityProperties("someone-else", Duration.ofHours(1),
                paths.privatePath(), paths.publicPath());
        SecurityProperties verifying = properties(keys);

        String token = configuration.jwtIssuer(issuing, Clock.systemUTC())
                .issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));

        assertThrows(JwtException.class, () -> configuration.jwtDecoder(verifying).decode(token));
    }

    @Test
    void rejectsATokenSignedWithAnHmacSecret() throws IOException {
        SecurityProperties properties = properties(keys);
        JwtDecoder decoder = configuration.jwtDecoder(properties);

        // The earlier scheme signed with a shared secret. A verifier that still accepted that shape would undo the
        // whole point of RS256, so the decoder must reject the algorithm, not only the signature bytes.
        String token = io.jsonwebtoken.Jwts.builder()
                .issuer(ISSUER)
                .subject("ops.alice")
                .claim("roles", List.of(FinflowRoles.ADMIN.name()))
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 600_000))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                        "finflow-test-secret-that-is-long-enough-32".getBytes(StandardCharsets.UTF_8)),
                        io.jsonwebtoken.Jwts.SIG.HS256)
                .compact();

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void rejectsAnExpiredToken() throws IOException {
        SecurityProperties properties = properties(keys);
        JwtDecoder decoder = configuration.jwtDecoder(properties);

        String expired = io.jsonwebtoken.Jwts.builder()
                .issuer(ISSUER)
                .subject("ops.alice")
                .claim("roles", List.of(FinflowRoles.OPERATOR.name()))
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(JwtKeys.privateKey(properties), io.jsonwebtoken.Jwts.SIG.RS256)
                .compact();

        assertThrows(JwtException.class, () -> decoder.decode(expired));
    }

    @Test
    void refusesAConfigurationWithoutAKey() {
        SecurityProperties properties = new SecurityProperties(ISSUER, Duration.ofHours(1), "", "");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> configuration.jwtDecoder(properties));

        assertTrue(failure.getMessage().contains("JWT_PUBLIC_KEY_PATH"));
    }

    @Test
    void refusesAFileThatIsNotAPemKey() throws IOException {
        Path notAKey = keys.resolve("not-a-key.pem");
        Files.writeString(notAKey, "this is not a key\n");
        KeyPaths paths = writePair(keys);
        SecurityProperties properties = new SecurityProperties(ISSUER, Duration.ofHours(1),
                paths.privatePath(), notAKey.toString());

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> configuration.jwtDecoder(properties));

        assertTrue(failure.getMessage().contains("PUBLIC KEY"));
    }

    @Test
    void refusesATokenWithoutRoles() throws IOException {
        SecurityProperties properties = properties(keys);

        assertThrows(IllegalArgumentException.class,
                () -> configuration.jwtIssuer(properties, Clock.systemUTC()).issue("ops.alice", Set.of()));
    }

    @Test
    void refreshTokensAreRejectedOnApisAndAcceptedOnlyByTheRefreshDecoder() throws IOException {
        SecurityProperties properties = properties(keys);
        JwtIssuer issuer = configuration.jwtIssuer(properties, Clock.systemUTC());

        String refresh = issuer.issueRefresh("ops.alice", Set.of(FinflowRoles.OPERATOR.name()),
                Duration.ofHours(8));
        Jwt decoded = JwtVerification.refreshTokenDecoder(properties).decode(refresh);

        assertEquals("refresh", decoded.getClaimAsString("token_use"));
        assertEquals("ops.alice", decoded.getSubject());
        assertEquals(List.of("OPERATOR"), decoded.getClaimAsStringList("roles"));
        assertTrue(decoded.getExpiresAt().isAfter(decoded.getIssuedAt().plus(Duration.ofHours(7))));
        assertThrows(JwtException.class, () -> configuration.jwtDecoder(properties).decode(refresh),
                "a refresh token must never work as an API bearer token");

        String access = issuer.issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));
        assertEquals("access", configuration.jwtDecoder(properties).decode(access).getClaimAsString("token_use"));
        assertThrows(JwtException.class,
                () -> JwtVerification.refreshTokenDecoder(properties).decode(access),
                "an access token must not be accepted for refresh");
    }

    @Test
    void accessTokensWithoutTokenUseClaimStillVerify() throws IOException {
        SecurityProperties properties = properties(keys);
        // Tokens issued before the token_use claim existed must keep working until they expire.
        String legacy = io.jsonwebtoken.Jwts.builder()
                .id("legacy-token")
                .issuer(ISSUER)
                .subject("ops.alice")
                .claim("roles", List.of(FinflowRoles.OPERATOR.name()))
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 600_000))
                .signWith(JwtKeys.privateKey(properties), io.jsonwebtoken.Jwts.SIG.RS256)
                .compact();

        Jwt jwt = configuration.jwtDecoder(properties).decode(legacy);
        assertEquals("ops.alice", jwt.getSubject());
        assertThrows(JwtException.class,
                () -> JwtVerification.refreshTokenDecoder(properties).decode(legacy));
    }

    private SecurityProperties properties(Path directory) throws IOException {
        KeyPaths paths = writePair(directory);
        return new SecurityProperties(ISSUER, Duration.ofHours(1), paths.privatePath(), paths.publicPath());
    }

    private record KeyPaths(String privatePath, String publicPath) {
    }

    private static KeyPaths writePair(Path directory) throws IOException {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            Path privateFile = directory.resolve("private.pem");
            Path publicFile = directory.resolve("public.pem");
            Files.writeString(privateFile, pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
            Files.writeString(publicFile, pem("PUBLIC KEY", pair.getPublic().getEncoded()));
            return new KeyPaths(privateFile.toString(), publicFile.toString());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("RSA is not available in this JVM", failure);
        }
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder().encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }
}
