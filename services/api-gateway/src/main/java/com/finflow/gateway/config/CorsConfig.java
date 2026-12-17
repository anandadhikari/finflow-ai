package com.finflow.gateway.config;

import com.finflow.gateway.web.CorrelationIdFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * CORS for the API gateway. The frontend calls the gateway from another origin, so the browser needs the
 * allowed origin, methods and request headers in the preflight answer. Only the headers the API actually uses
 * are allowed, the response headers the client reads are exposed, and credentials (cookies) stay off because
 * callers authenticate with a bearer token.
 */
@Configuration
public class CorsConfig {

    /** Only methods the API implements (plus OPTIONS for the preflight itself). */
    private static final List<String> ALLOWED_METHODS = List.of("GET", "POST", "PATCH", "OPTIONS");

    private static final List<String> ALLOWED_HEADERS = List.of(
            HttpHeaders.AUTHORIZATION,
            HttpHeaders.CONTENT_TYPE,
            "Idempotency-Key",
            CorrelationIdFilter.HEADER);

    /** {@code Retry-After} is read on 429; the correlation id helps the client quote a request in support. */
    private static final List<String> EXPOSED_HEADERS = List.of(
            HttpHeaders.RETRY_AFTER,
            CorrelationIdFilter.HEADER);

    private static final long PREFLIGHT_MAX_AGE_SECONDS = 3600L;

    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(properties.allowedOrigins());
        configuration.setAllowedMethods(ALLOWED_METHODS);
        configuration.setAllowedHeaders(ALLOWED_HEADERS);
        configuration.setExposedHeaders(EXPOSED_HEADERS);
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(PREFLIGHT_MAX_AGE_SECONDS);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
