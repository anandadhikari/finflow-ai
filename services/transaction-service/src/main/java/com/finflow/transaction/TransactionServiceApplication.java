package com.finflow.transaction;

import com.finflow.observability.FinflowObservabilityConfiguration;
import com.finflow.security.FinflowSecurityConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@Import({FinflowSecurityConfiguration.class, FinflowObservabilityConfiguration.class})
public class TransactionServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(TransactionServiceApplication.class, args);
    }
}
