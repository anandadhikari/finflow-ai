package com.finflow.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @param issuer value of the {@code iss} claim; a token with another issuer is rejected
 * @param ttl    lifetime of an issued token
 * @param secret HMAC-SHA256 key material, at least 32 characters, supplied through {@code JWT_SECRET}
 */
@ConfigurationProperties("finflow.security")
public record SecurityProperties(String issuer, Duration ttl, String secret) {
}
