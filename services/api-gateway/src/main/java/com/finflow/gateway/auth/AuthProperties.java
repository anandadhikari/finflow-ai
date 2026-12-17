package com.finflow.gateway.auth;

import com.finflow.security.FinflowRoles;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Demo user directory. Passwords are BCrypt hashes supplied through environment variables, never plain text in
 * the repository; a real deployment replaces this with an identity provider.
 *
 * @param refreshTtl lifetime of a refresh token; a session keeps working while the client rotates it
 */
@ConfigurationProperties("finflow.auth")
public record AuthProperties(List<User> users, Duration refreshTtl) {

    private static final Duration DEFAULT_REFRESH_TTL = Duration.ofHours(8);

    public AuthProperties {
        users = users == null ? List.of() : users.stream()
                .filter(user -> user.username() != null && !user.username().isBlank())
                .toList();
        refreshTtl = refreshTtl == null ? DEFAULT_REFRESH_TTL : refreshTtl;
        if (refreshTtl.isZero() || refreshTtl.isNegative()) {
            throw new IllegalArgumentException("finflow.auth.refresh-ttl must be positive");
        }
        users.forEach(user -> {
            if (user.roles() == null || user.roles().isEmpty()) {
                throw new IllegalArgumentException("user '%s' has no roles".formatted(user.username()));
            }
            user.roles().forEach(role -> {
                try {
                    FinflowRoles.valueOf(role);
                } catch (IllegalArgumentException unknown) {
                    throw new IllegalArgumentException(
                            "user '%s' has unknown role '%s'".formatted(user.username(), role), unknown);
                }
            });
        });
    }

    /** Role names, de-duplicated and upper-cased by the binding. */
    public record User(String username, String passwordHash, Set<String> roles) {

        public Set<String> normalisedRoles() {
            return roles.stream().map(String::toUpperCase).collect(Collectors.toUnmodifiableSet());
        }
    }
}
