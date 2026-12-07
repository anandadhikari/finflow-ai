package com.finflow.gateway.auth;

import com.finflow.security.JwtIssuer;
import com.finflow.security.SecurityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.Set;

/** Checks the demo user directory and mints an access token. */
@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);

    private final AuthProperties authProperties;
    private final SecurityProperties securityProperties;
    private final JwtIssuer issuer;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public TokenService(AuthProperties authProperties,
                        SecurityProperties securityProperties,
                        JwtIssuer issuer) {
        this.authProperties = authProperties;
        this.securityProperties = securityProperties;
        this.issuer = issuer;
        if (authProperties.users().isEmpty()) {
            log.warn("No users are configured; every token request will be rejected. Set AUTH_USERS_* variables.");
        }
    }

    public TokenResponse issue(TokenRequest request) {
        AuthProperties.User user = find(request.username())
                .filter(candidate -> matches(request.password(), candidate))
                .orElseThrow(InvalidCredentialsException::new);

        Set<String> roles = user.normalisedRoles();
        String token = issuer.issue(user.username(), roles);
        log.info("Issued a token for {} with roles {}", user.username(), roles);
        return new TokenResponse(token, "Bearer", securityProperties.ttl().toSeconds(), roles);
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
