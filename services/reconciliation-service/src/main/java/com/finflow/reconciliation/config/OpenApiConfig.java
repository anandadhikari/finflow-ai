package com.finflow.reconciliation.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI reconciliationServiceOpenApi(@Value("${info.app.version:0.1.0}") String version) {
        return new OpenAPI().info(new Info()
                .title("FinFlow Reconciliation Service API")
                .version(version)
                .description("""
                        Ingests settlement CSV files, matches them against a projection of internal
                        transactions kept up to date from transaction-events, and records deterministic
                        reconciliation results and exceptions. No AI component may change a result.
                        """));
    }
}
