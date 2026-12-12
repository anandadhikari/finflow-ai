package com.finflow.transaction.config;

import com.finflow.security.FinflowSecurityConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/** Transaction APIs are for signed-in operators, administrators and internal services. */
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
                // Operational endpoints (DLT replay) are administrator-only.
                .requestMatchers(HttpMethod.POST, "/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/**").hasAnyRole("OPERATOR", "ADMIN", "SERVICE")
                .anyRequest().denyAll());

        return FinflowSecurityConfiguration.applyApiDefaults(http, converter).build();
    }
}
