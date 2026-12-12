package com.finflow.notification.config;

import com.finflow.security.FinflowSecurityConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/** Notification history is read-only and available to signed-in operators, administrators and services. */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtAuthenticationConverter converter)
            throws Exception {
        http.authorizeHttpRequests(authorize -> authorize
                .requestMatchers(
                        "/actuator/health/**",
                        "/error",
                        "/actuator/info",
                        // Scraped by Prometheus inside the network; restrict at the ingress in a deployment.
                        "/actuator/prometheus",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/notifications/**")
                .hasAnyRole("OPERATOR", "ADMIN", "SERVICE")
                .requestMatchers(HttpMethod.POST, "/api/v1/admin/**").hasRole("ADMIN")
                .anyRequest().denyAll());

        return FinflowSecurityConfiguration.applyApiDefaults(http, converter).build();
    }
}
