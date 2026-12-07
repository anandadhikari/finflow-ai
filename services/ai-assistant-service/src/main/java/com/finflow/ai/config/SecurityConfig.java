package com.finflow.ai.config;

import com.finflow.security.FinflowSecurityConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Operators can investigate and search; only administrators may change what the assistant treats as
 * documentation (AGENTS.md §11: AI endpoints and retrieved data are role-restricted).
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtAuthenticationConverter converter)
            throws Exception {
        http.authorizeHttpRequests(authorize -> authorize
                .requestMatchers(
                        "/actuator/health/**",
                            "/error",   // aggregate, liveness and readiness (Kubernetes probes)
                        "/actuator/info",
                        // Scraped by Prometheus inside the network; restrict at the ingress in a deployment.
                        "/actuator/prometheus",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/ai/knowledge/upload").hasRole("ADMIN")
                .requestMatchers("/api/v1/ai/**").hasAnyRole("OPERATOR", "ADMIN")
                .anyRequest().denyAll());

        return FinflowSecurityConfiguration.applyApiDefaults(http, converter).build();
    }
}
