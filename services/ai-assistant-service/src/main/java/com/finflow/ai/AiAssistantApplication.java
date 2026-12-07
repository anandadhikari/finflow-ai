package com.finflow.ai;

import com.finflow.ai.config.AiProperties;
import com.finflow.observability.FinflowObservabilityConfiguration;
import com.finflow.security.FinflowSecurityConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@EnableConfigurationProperties(AiProperties.class)
@Import({FinflowSecurityConfiguration.class, FinflowObservabilityConfiguration.class})
public class AiAssistantApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiAssistantApplication.class, args);
    }
}
