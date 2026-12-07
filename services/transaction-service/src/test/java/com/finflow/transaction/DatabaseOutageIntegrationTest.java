package com.finflow.transaction;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "PostgreSQL unavailable" from the AGENTS.md failure matrix.
 *
 * <p>The data source points at a closed port, so every request hits a refused connection exactly as it
 * would during a database outage. Schema validation and Flyway are off because there is no database to
 * run them against; the subject of this test is the HTTP behaviour, not the schema. A lost connection
 * must produce the ordinary error shape with {@code 503} (retryable) instead of a {@code 500} that looks
 * like a bug, and no internal detail may leak into the body.
 *
 * <p>Recovery after the database returns is not covered here: Testcontainers recreates a stopped
 * container on a new port, which would need a fixed host port to be meaningful. The Kafka outage test
 * covers recovery-after-outage for the outbox.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/finflow_transaction",
        "spring.datasource.hikari.connection-timeout=1000",
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none",
        // No metadata to read, so Hibernate needs the dialect named explicitly.
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false",
        "finflow.outbox.poll-interval-ms=60000",
        // Nothing to talk to in this test either; fail Kafka admin calls fast instead of waiting.
        "spring.kafka.bootstrap-servers=127.0.0.1:1",
        "spring.kafka.admin.properties.default.api.timeout.ms=1000",
        "spring.kafka.admin.properties.request.timeout.ms=1000",
        "spring.kafka.listener.auto-startup=false",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class DatabaseOutageIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void answers503WhenTheDatabaseIsUnreachable() throws Exception {
        mockMvc.perform(get("/api/v1/transactions/{id}", UUID.randomUUID()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.error").value("Service Unavailable"))
                .andExpect(jsonPath("$.message").value("The database is unavailable; retry shortly"))
                .andExpect(jsonPath("$.path").value(startsWith("/api/v1/transactions/")));
    }

    @Test
    void doesNotAcceptAWriteWhileTheDatabaseIsUnreachable() throws Exception {
        String body = """
                {"customerId":"%s","amount":10.00,"currency":"INR","paymentMethod":"UPI"}
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/transactions")
                        .header("Idempotency-Key", "outage-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }
}
