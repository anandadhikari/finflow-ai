package com.finflow.transaction.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI transactionServiceOpenApi(@Value("${info.app.version:0.1.0}") String version) {
        return new OpenAPI().info(new Info()
                .title("FinFlow Transaction Service API")
                .version(version)
                .description("""
                        Creates and tracks transactions. Create calls require an Idempotency-Key header;
                        replaying the same key for the same customer returns the original transaction.
                        """));
    }
}
