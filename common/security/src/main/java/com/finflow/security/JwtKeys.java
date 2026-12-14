package com.finflow.security;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Loads the RS256 key pair from the configured PEM locations.
 *
 * <p>Verification needs only the public key, so five of the six services hold no key that can mint a token. The
 * private key reaches the gateway and the AI assistant (which mints its own SERVICE token) and nothing else.
 * A missing or unreadable key fails at startup instead of accepting no token or a token from another key.
 */
final class JwtKeys {

    private static final String CLASSPATH_PREFIX = "classpath:";
    private static final String RSA = "RSA";

    private JwtKeys() {
    }

    static RSAPrivateKey privateKey(SecurityProperties properties) {
        validate(properties);
        String pem = read(properties.privateKeyPath(), "JWT_PRIVATE_KEY_PATH");
        try {
            byte[] der = Base64.getMimeDecoder().decode(pemBody(pem, "PRIVATE KEY"));
            return (RSAPrivateKey) KeyFactory.getInstance(RSA).generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (NoSuchAlgorithmException | InvalidKeySpecException | ClassCastException failure) {
            throw new IllegalStateException("JWT_PRIVATE_KEY_PATH is not a PKCS#8 RSA private key in PEM form: "
                    + properties.privateKeyPath(), failure);
        }
    }

    static RSAPublicKey publicKey(SecurityProperties properties) {
        validate(properties);
        String pem = read(properties.publicKeyPath(), "JWT_PUBLIC_KEY_PATH");
        try {
            byte[] der = Base64.getMimeDecoder().decode(pemBody(pem, "PUBLIC KEY"));
            return (RSAPublicKey) KeyFactory.getInstance(RSA).generatePublic(new X509EncodedKeySpec(der));
        } catch (NoSuchAlgorithmException | InvalidKeySpecException | ClassCastException failure) {
            throw new IllegalStateException("JWT_PUBLIC_KEY_PATH is not an X.509 RSA public key in PEM form: "
                    + properties.publicKeyPath(), failure);
        }
    }

    private static void validate(SecurityProperties properties) {
        if (properties.issuer() == null || properties.issuer().isBlank()) {
            throw new IllegalStateException("finflow.security.issuer must be set; set JWT_ISSUER");
        }
        if (properties.ttl() == null || properties.ttl().isZero() || properties.ttl().isNegative()) {
            throw new IllegalStateException("finflow.security.ttl must be positive; set JWT_TTL");
        }
    }

    private static String read(String location, String variable) {
        if (location == null || location.isBlank()) {
            throw new IllegalStateException(variable + " must name the key file; set " + variable);
        }
        try (InputStream input = resource(location).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(new IOException(
                    "Cannot read the key named by " + variable + ": " + location, failure));
        }
    }

    private static Resource resource(String location) throws IOException {
        if (location.startsWith(CLASSPATH_PREFIX)) {
            return new ClassPathResource(location.substring(CLASSPATH_PREFIX.length()));
        }
        return new UrlResource(java.nio.file.Path.of(location).toUri());
    }

    /** The base64 body between the PEM header and footer. */
    private static String pemBody(String pem, String type) {
        String body = pem
                .replace("-----BEGIN " + type + "-----", "")
                .replace("-----END " + type + "-----", "");
        if (body.equals(pem)) {
            throw new IllegalStateException("The PEM file has no " + type + " header; it is not a PEM key.");
        }
        return body.strip();
    }
}
