package com.finflow.payment.gateway;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An open circuit means the gateway was never called, so the client must say so with an exception instead of
 * inventing a decline. Callers turn that into a Kafka retry or a {@code 503}.
 */
class PaymentGatewayClientTest {

    @Test
    void throwsInsteadOfReturningADeclineWhenTheCircuitIsOpen() {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.ofDefaults());
        registry.circuitBreaker("paymentGateway").transitionToOpenState();
        PaymentGatewayClient client = new PaymentGatewayClient(new SimulatedPaymentGateway(properties()), registry);

        GatewayUnavailableException unavailable = assertThrows(GatewayUnavailableException.class,
                () -> client.charge(request()));

        assertEquals("GATEWAY_UNAVAILABLE", GatewayUnavailableException.CODE);
        assertEquals(CircuitBreaker.State.OPEN, client.state());
        assertTrue(unavailable.getMessage().contains("PAY-TEST:1"),
                "the message names the charge that was not attempted");
    }

    @Test
    void rethrowsTheTimeoutWhileTheCircuitIsClosed() {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.ofDefaults());
        PaymentGatewayClient client = new PaymentGatewayClient(simulatorThatTimesOut(), registry);

        assertThrows(GatewayTimeoutException.class, () -> client.charge(request()));
    }

    private static SimulatedPaymentGateway simulatorThatTimesOut() {
        GatewayProperties properties = new GatewayProperties();
        properties.setDeclinePercent(0);
        properties.setTimeoutPercent(100);
        return new SimulatedPaymentGateway(properties);
    }

    private static GatewayProperties properties() {
        GatewayProperties properties = new GatewayProperties();
        properties.setDeclinePercent(0);
        properties.setTimeoutPercent(0);
        return properties;
    }

    private static GatewayRequest request() {
        return new GatewayRequest("PAY-TEST", "TXN-TEST-1", new BigDecimal("2500.00"), "INR", 1);
    }
}
