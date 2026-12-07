package com.finflow.payment.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI paymentServiceOpenApi(@Value("${info.app.version:0.1.0}") String version) {
        return new OpenAPI().info(new Info()
                .title("FinFlow Payment Service API")
                .version(version)
                .description("""
                        Runs payments against a deterministic simulated gateway. Payments are normally
                        started by a TransactionCreated event; the REST endpoints are for manual
                        initiation, status checks, retries and simulated gateway callbacks.
                        """));
    }
}
