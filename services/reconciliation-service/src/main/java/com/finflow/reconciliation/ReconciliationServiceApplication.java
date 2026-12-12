package com.finflow.reconciliation;

import com.finflow.observability.FinflowObservabilityConfiguration;
import com.finflow.security.FinflowSecurityConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Reconciliation Service: settlement ingestion, deterministic matching and exception management. */
@SpringBootApplication
@EnableScheduling
@Import({FinflowSecurityConfiguration.class, FinflowObservabilityConfiguration.class})
public class ReconciliationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReconciliationServiceApplication.class, args);
    }
}
