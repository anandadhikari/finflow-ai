package com.finflow.gateway;

import com.finflow.gateway.auth.AuthProperties;
import com.finflow.gateway.config.CorsProperties;
import com.finflow.gateway.ratelimit.RateLimitProperties;
import com.finflow.observability.FinflowObservabilityConfiguration;
import com.finflow.security.FinflowSecurityConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@EnableConfigurationProperties({AuthProperties.class, CorsProperties.class, RateLimitProperties.class})
@Import({FinflowSecurityConfiguration.class, FinflowObservabilityConfiguration.class})
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
