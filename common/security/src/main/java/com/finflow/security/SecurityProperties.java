package com.finflow.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @param issuer         value of the {@code iss} claim; a token with another issuer is rejected
 * @param ttl            lifetime of an issued token
 * @param privateKeyPath PKCS#8 PEM private key used to sign, as a file path or a {@code classpath:} location,
 *                       supplied through {@code JWT_PRIVATE_KEY_PATH}; only the services that mint tokens set it
 * @param publicKeyPath  X.509 PEM public key used to verify, supplied through {@code JWT_PUBLIC_KEY_PATH}
 */
@ConfigurationProperties("finflow.security")
public record SecurityProperties(String issuer, Duration ttl, String privateKeyPath, String publicKeyPath) {
}
