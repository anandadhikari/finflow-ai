package com.finflow.security;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Builds the two RS256 decoders: one for access tokens and one for refresh tokens.
 *
 * <p>Both check the signature, the issuer and the timestamps. They differ in the {@code token_use} claim, so a
 * refresh token can never be presented as a bearer token on an API, and an access token cannot be used to refresh.
 * Access tokens issued before the claim existed have no {@code token_use} value and are still accepted until they
 * expire; every newly issued token carries it.
 */
public final class JwtVerification {

    /** Claim that separates access tokens from refresh tokens. */
    public static final String TOKEN_USE_CLAIM = "token_use";
    public static final String ACCESS = "access";
    public static final String REFRESH = "refresh";

    private JwtVerification() {
    }

    /** Decoder for API bearer tokens: rejects refresh tokens. */
    public static JwtDecoder accessTokenDecoder(SecurityProperties properties) {
        return decoder(properties, ACCESS, true);
    }

    /** Decoder for refresh tokens: accepts only tokens minted with {@code token_use=refresh}. */
    public static JwtDecoder refreshTokenDecoder(SecurityProperties properties) {
        return decoder(properties, REFRESH, false);
    }

    private static JwtDecoder decoder(SecurityProperties properties, String expectedUse, boolean allowAbsent) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(JwtKeys.publicKey(properties))
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.issuer()),
                tokenUse(expectedUse, allowAbsent)));
        return decoder;
    }

    private static OAuth2TokenValidator<Jwt> tokenUse(String expectedUse, boolean allowAbsent) {
        return jwt -> {
            String actualUse = jwt.getClaimAsString(TOKEN_USE_CLAIM);
            if (actualUse == null && allowAbsent) {
                return OAuth2TokenValidatorResult.success();
            }
            if (expectedUse.equals(actualUse)) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "unexpected token_use claim", null));
        };
    }
}
