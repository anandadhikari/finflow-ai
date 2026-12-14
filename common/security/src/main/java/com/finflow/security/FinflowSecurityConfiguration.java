package com.finflow.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.time.Clock;

/**
 * Shared JWT wiring. Every service imports it and adds its own authorization rules; the issuer lives only in the
 * gateway (plus the SERVICE token the AI assistant mints for its one internal call).
 */
@Configuration
@EnableConfigurationProperties(SecurityProperties.class)
public class FinflowSecurityConfiguration {

    @Bean
    public Clock securityClock() {
        return Clock.systemUTC();
    }

    /**
     * Present only where a token is minted, so a service that only validates needs no private key at all.
     */
    @Bean
    @ConditionalOnProperty(prefix = "finflow.security", name = "private-key-path")
    public JwtIssuer jwtIssuer(SecurityProperties properties, Clock clock) {
        return new JwtIssuer(properties, clock);
    }

    /** Validates the RS256 signature, issuer and timestamps. A token from another issuer is rejected. */
    @Bean
    public JwtDecoder jwtDecoder(SecurityProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(JwtKeys.publicKey(properties))
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.issuer()));
        return decoder;
    }

    /** Maps the {@code roles} claim to {@code ROLE_*} authorities. */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    /**
     * Stateless API defaults for a service: no CSRF (there are no cookies), no session, no form login, bearer
     * tokens only, and JSON 401/403 bodies that match the rest of the API.
     */
    public static HttpSecurity applyApiDefaults(HttpSecurity http, JwtAuthenticationConverter converter)
            throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .oauth2ResourceServer(resource -> resource
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint((request, response, failure) ->
                                SecurityErrorWriter.unauthorized(response, request.getRequestURI()))
                        .accessDeniedHandler((request, response, failure) ->
                                SecurityErrorWriter.forbidden(response, request.getRequestURI())));
        return http;
    }
}
