package com.finflow.gateway.auth;

import com.finflow.security.JwtIssuer;
import com.finflow.security.JwtVerification;
import com.finflow.security.SecurityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.Set;

/**
 * Checks the demo user directory, mints access and refresh tokens, rotates a refresh token and revokes a token
 * pair on logout. Token ids are stored in Redis by {@link RevocationStore}; no token itself is stored.
 */
@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthProperties authProperties;
    private final SecurityProperties securityProperties;
    private final JwtIssuer issuer;
    private final JwtDecoder accessTokenDecoder;
    private final JwtDecoder refreshTokenDecoder;
    private final RevocationStore revocationStore;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public TokenService(AuthProperties authProperties,
                        SecurityProperties securityProperties,
                        JwtIssuer issuer,
                        JwtDecoder accessTokenDecoder,
                        RevocationStore revocationStore) {
        this.authProperties = authProperties;
        this.securityProperties = securityProperties;
        this.issuer = issuer;
        this.accessTokenDecoder = accessTokenDecoder;
        this.refreshTokenDecoder = JwtVerification.refreshTokenDecoder(securityProperties);
        this.revocationStore = revocationStore;
        if (authProperties.users().isEmpty()) {
            log.warn("No users are configured; every token request will be rejected. Set AUTH_USERS_* variables.");
        }
    }

    public TokenResponse issue(TokenRequest request) {
        AuthProperties.User user = find(request.username())
                .filter(candidate -> matches(request.password(), candidate))
                .orElseThrow(InvalidCredentialsException::new);

        Set<String> roles = user.normalisedRoles();
        String access = issuer.issue(user.username(), roles);
        String refresh = issuer.issueRefresh(user.username(), roles, authProperties.refreshTtl());
        log.info("Issued a token pair for {} with roles {}", user.username(), roles);
        return response(access, refresh, roles);
    }

    /**
     * Exchanges a refresh token for a new access and refresh token. The old refresh token is revoked in the same
     * step, so a second use, including a concurrent one, gets the same 401 as an expired or tampered token.
     */
    public TokenResponse refresh(RefreshRequest request) {
        Jwt refresh = decodeRefresh(request.refreshToken());
        String tokenId = refresh.getId();
        if (tokenId == null) {
            throw new InvalidRefreshTokenException();
        }
        AuthProperties.User user = find(refresh.getSubject())
                .orElseThrow(InvalidRefreshTokenException::new);
        if (!revocationStore.revokeOnce(tokenId, refresh.getExpiresAt())) {
            throw new InvalidRefreshTokenException();
        }

        Set<String> roles = user.normalisedRoles();
        String access = issuer.issue(user.username(), roles);
        String nextRefresh = issuer.issueRefresh(user.username(), roles, authProperties.refreshTtl());
        log.info("Refreshed a token pair for {}", user.username());
        return response(access, nextRefresh, roles);
    }

    /**
     * Revokes the presented access token (when the bearer header holds a valid one) and the presented refresh
     * token (when the body holds a valid one). The call is idempotent: an expired or unknown token is ignored,
     * because the caller just wants to sign out.
     */
    public void logout(String authorizationHeader, LogoutRequest request) {
        if (authorizationHeader != null && authorizationHeader.startsWith(BEARER_PREFIX)) {
            try {
                revoke(accessTokenDecoder.decode(authorizationHeader.substring(BEARER_PREFIX.length())));
            } catch (JwtException alreadyInvalid) {
                // Nothing to revoke: the access token is expired or was never valid.
            }
        }
        String refreshToken = request == null ? null : request.refreshToken();
        if (refreshToken != null && !refreshToken.isBlank()) {
            try {
                revoke(refreshTokenDecoder.decode(refreshToken));
            } catch (JwtException alreadyInvalid) {
                // Nothing to revoke: the refresh token is expired or was never valid.
            }
        }
    }

    private void revoke(Jwt jwt) {
        if (jwt.getId() != null) {
            revocationStore.revoke(jwt.getId(), jwt.getExpiresAt());
        }
    }

    private Jwt decodeRefresh(String refreshToken) {
        try {
            return refreshTokenDecoder.decode(refreshToken);
        } catch (JwtException invalid) {
            throw new InvalidRefreshTokenException();
        }
    }

    private TokenResponse response(String access, String refresh, Set<String> roles) {
        return new TokenResponse(access, refresh, "Bearer", securityProperties.ttl().toSeconds(), roles);
    }

    private Optional<AuthProperties.User> find(String username) {
        return authProperties.users().stream()
                .filter(user -> user.username().equals(username))
                .findFirst();
    }

    private boolean matches(String rawPassword, AuthProperties.User user) {
        String hash = user.passwordHash();
        if (hash == null || hash.isBlank()) {
            return false;
        }
        return passwordEncoder.matches(rawPassword, hash);
    }
}
