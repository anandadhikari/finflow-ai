package com.finflow.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Browser origins allowed to call the gateway.
 *
 * <p>The default is the local frontend dev server ({@code http://localhost:5173}, Vite). A deployment with a
 * different frontend origin supplies a comma-separated list through {@code CORS_ALLOWED_ORIGINS}. Wildcards are
 * rejected: authentication uses bearer tokens, so there is no reason to open the API to every origin.
 *
 * @param allowedOrigins exact origins (scheme, host and port); never a pattern
 */
@ConfigurationProperties("finflow.gateway.cors")
public record CorsProperties(List<String> allowedOrigins) {

    public CorsProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : allowedOrigins.stream()
                .filter(origin -> origin != null && !origin.isBlank())
                .map(String::trim)
                .toList();
        if (allowedOrigins.isEmpty()) {
            throw new IllegalArgumentException(
                    "finflow.gateway.cors.allowed-origins must name at least one origin");
        }
        if (allowedOrigins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalArgumentException(
                    "finflow.gateway.cors.allowed-origins must list exact origins, not wildcards");
        }
    }
}
