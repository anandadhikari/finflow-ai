package com.finflow.notification;

import com.finflow.observability.FinflowObservabilityConfiguration;
import com.finflow.security.FinflowSecurityConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Notification Service: reconciliation alerts delivered as simulated email/webhook notifications. */
@SpringBootApplication
@EnableScheduling
@Import({FinflowSecurityConfiguration.class, FinflowObservabilityConfiguration.class})
public class NotificationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationServiceApplication.class, args);
    }
}
