package com.finflow.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.repository.PaymentAttemptRepository;
import com.finflow.payment.repository.PaymentRepository;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The circuit breaker around the payment gateway. The simulator times out on every first attempt and the
 * circuit is configured to open after two failures, so the sequence is deterministic: two payments record
 * {@code GATEWAY_TIMEOUT}, the circuit opens, and the third request answers {@code 503} without charging
 * anything.
 *
 * <p>The point of the {@code 503} (and not a {@code FAILED} payment): an open circuit is local knowledge
 * that the dependency is down, not the gateway's answer, so it must not become a financial outcome. The
 * payment stays {@code PENDING} with its attempt budget untouched for a later retry.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.payment.gateway.decline-percent=0",
        "finflow.payment.gateway.timeout-percent=100",
        "resilience4j.circuitbreaker.instances.paymentGateway.sliding-window-size=2",
        "resilience4j.circuitbreaker.instances.paymentGateway.minimum-number-of-calls=2",
        "resilience4j.circuitbreaker.instances.paymentGateway.failure-rate-threshold=50",
        "resilience4j.circuitbreaker.instances.paymentGateway.wait-duration-in-open-state=60s",
        "resilience4j.circuitbreaker.instances.paymentGateway.permitted-number-of-calls-in-half-open-state=2",
        "finflow.outbox.poll-interval-ms=200",
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops.alice", roles = "OPERATOR")
class PaymentCircuitBreakerIntegrationTest {

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    private static final KafkaContainer KAFKA = kafkaContainer();

    private static KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse("apache/kafka:3.9.0"))
                .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,BROKER://:9093,CONTROLLER://:9094");
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CircuitBreakerRegistry circuitBreakers;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private PaymentAttemptRepository attempts;

    @Test
    void opensAfterRepeatedGatewayFailuresAndRefusesTheNextChargeWithoutSettlingIt() throws Exception {
        assertEquals("GATEWAY_TIMEOUT", process().get("failureCode").asText());
        assertEquals("GATEWAY_TIMEOUT", process().get("failureCode").asText());
        assertEquals(CircuitBreaker.State.OPEN,
                circuitBreakers.circuitBreaker("paymentGateway").getState());

        UUID transactionId = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/payments/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(processBody(transactionId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value("The payment gateway is unavailable; retry shortly"));

        PaymentEntity parked = payments.findByTransactionId(transactionId).orElseThrow();
        assertEquals(PaymentStatus.PENDING, parked.getStatus(),
                "an open circuit must leave the payment pending, not fail it");
        assertEquals(1, parked.getAttemptNumber(), "nothing was charged, so no attempt was consumed");
        assertEquals(0, attempts.findByPaymentIdOrderByAttemptNumberAsc(parked.getId()).size(),
                "no gateway answer exists, so no attempt may be recorded");
    }

    private JsonNode process() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/payments/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(processBody(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String processBody(UUID transactionId) {
        return """
                {"transactionId":"%s","transactionRef":"%s","customerId":"%s","amount":250.00,"currency":"INR"}
                """.formatted(transactionId, "TXN-" + UUID.randomUUID(), UUID.randomUUID());
    }
}
