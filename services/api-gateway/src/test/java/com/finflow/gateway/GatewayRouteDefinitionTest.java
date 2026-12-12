package com.finflow.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the ordering in the shipped {@code application.yml}. Spring Cloud Gateway MVC uses the first matching
 * route, so every specific admin route must stay ahead of the generic {@code /api/v1/admin/**} route; an
 * integration test with stub backends would only prove the ordering the test itself declares.
 */
class GatewayRouteDefinitionTest {

    private static final String PREFIX = "spring.cloud.gateway.server.webmvc.routes";

    @Test
    void specificAdminRoutesPrecedeTheGenericAdminRoute() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        PropertySource<?> properties = sources.get(0);

        int projection = -1;
        int transactionDlt = -1;
        int reconciliationDlt = -1;
        int notificationDlt = -1;
        int transactionOutbox = -1;
        int reconciliationOutbox = -1;
        int paymentOutbox = -1;
        int genericAdmin = -1;
        for (int index = 0; index < 50; index++) {
            Object predicate = properties.getProperty(PREFIX + "[" + index + "].predicates[0]");
            if (predicate == null) {
                break;
            }
            if ("Path=/api/v1/admin/projection/**".equals(predicate)) {
                projection = index;
            }
            if ("Path=/api/v1/admin/dlt/payment-events/**".equals(predicate)) {
                transactionDlt = index;
            }
            if ("Path=/api/v1/admin/dlt/transaction-events/**".equals(predicate)) {
                reconciliationDlt = index;
            }
            if ("Path=/api/v1/admin/dlt/reconciliation-events/**".equals(predicate)) {
                notificationDlt = index;
            }
            if ("Path=/api/v1/admin/outbox/transactions/**".equals(predicate)) {
                transactionOutbox = index;
            }
            if ("Path=/api/v1/admin/outbox/reconciliation/**".equals(predicate)) {
                reconciliationOutbox = index;
            }
            if ("Path=/api/v1/admin/outbox/payments/**".equals(predicate)) {
                paymentOutbox = index;
            }
            if ("Path=/api/v1/admin/**".equals(predicate)) {
                genericAdmin = index;
            }
        }

        assertTrue(projection >= 0, "the projection admin route must exist");
        assertTrue(transactionDlt >= 0, "the transaction DLT admin route must exist");
        assertTrue(reconciliationDlt >= 0, "the reconciliation DLT admin route must exist");
        assertTrue(notificationDlt >= 0, "the notification DLT admin route must exist");
        assertTrue(transactionOutbox >= 0, "the transaction outbox requeue route must exist");
        assertTrue(reconciliationOutbox >= 0, "the reconciliation outbox requeue route must exist");
        assertTrue(paymentOutbox >= 0, "the payment outbox requeue route must exist");
        assertTrue(genericAdmin >= 0, "the generic payment admin route must exist");
        assertTrue(projection < genericAdmin,
                "the projection route must be matched before /api/v1/admin/**");
        assertTrue(transactionDlt < genericAdmin,
                "the transaction DLT route must be matched before /api/v1/admin/**");
        assertTrue(reconciliationDlt < genericAdmin,
                "the reconciliation DLT route must be matched before /api/v1/admin/**");
        assertTrue(notificationDlt < genericAdmin,
                "the notification DLT route must be matched before /api/v1/admin/**");
        assertTrue(transactionOutbox < genericAdmin,
                "the transaction outbox route must be matched before /api/v1/admin/**");
        assertTrue(reconciliationOutbox < genericAdmin,
                "the reconciliation outbox route must be matched before /api/v1/admin/**");
        assertTrue(paymentOutbox < genericAdmin,
                "the payment outbox route must be matched before /api/v1/admin/**");
        assertEquals("${RECONCILIATION_SERVICE_URL:http://localhost:8083}",
                properties.getProperty(PREFIX + "[" + projection + "].uri"));
        assertEquals("${TRANSACTION_SERVICE_URL:http://localhost:8081}",
                properties.getProperty(PREFIX + "[" + transactionDlt + "].uri"));
        assertEquals("${RECONCILIATION_SERVICE_URL:http://localhost:8083}",
                properties.getProperty(PREFIX + "[" + reconciliationDlt + "].uri"));
        assertEquals("${NOTIFICATION_SERVICE_URL:http://localhost:8085}",
                properties.getProperty(PREFIX + "[" + notificationDlt + "].uri"));
        assertEquals("${TRANSACTION_SERVICE_URL:http://localhost:8081}",
                properties.getProperty(PREFIX + "[" + transactionOutbox + "].uri"));
        assertEquals("${RECONCILIATION_SERVICE_URL:http://localhost:8083}",
                properties.getProperty(PREFIX + "[" + reconciliationOutbox + "].uri"));
        assertEquals("${PAYMENT_SERVICE_URL:http://localhost:8082}",
                properties.getProperty(PREFIX + "[" + paymentOutbox + "].uri"));
    }
}
