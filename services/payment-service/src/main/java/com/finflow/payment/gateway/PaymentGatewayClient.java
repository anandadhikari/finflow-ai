package com.finflow.payment.gateway;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The only way this service reaches the payment gateway.
 *
 * <p>A circuit breaker guards the adapter: repeated failures stop the calls instead of retrying a dead
 * dependency for every payment.
 *
 * <p>Two kinds of failure leave this class:
 * <ul>
 *   <li>{@link GatewayTimeoutException} — the gateway was called and did not answer. Transient.</li>
 *   <li>{@link GatewayUnavailableException} — the circuit is open, so the gateway was <em>not</em>
 *       called. Transient, and no attempt was consumed.</li>
 * </ul>
 * Neither is a decline. Only {@link SimulatedPaymentGateway} can decline a payment, and only a returned
 * {@link GatewayResult} may be settled; an exception must never become a financial outcome. Callers either
 * let the Kafka error handler retry the record or report {@code 503} to the REST client.
 */
@Component
public class PaymentGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayClient.class);

    private final SimulatedPaymentGateway gateway;
    private final CircuitBreaker circuitBreaker;

    public PaymentGatewayClient(SimulatedPaymentGateway gateway, CircuitBreakerRegistry registry) {
        this.gateway = gateway;
        this.circuitBreaker = registry.circuitBreaker("paymentGateway");
    }

    public GatewayResult charge(GatewayRequest request) {
        try {
            return circuitBreaker.executeSupplier(() -> gateway.charge(request));
        } catch (CallNotPermittedException open) {
            log.warn("Payment gateway circuit is open; charge {} was not attempted", request.idempotencyKey());
            throw new GatewayUnavailableException(request.idempotencyKey());
        }
    }

    /**
     * Compensates a successful charge. Guarded by the same breaker as a charge: an open circuit means the
     * refund was not attempted, so the caller must retry the record rather than treat it as refunded.
     */
    public String refund(GatewayRequest request) {
        try {
            return circuitBreaker.executeSupplier(() -> gateway.refund(request));
        } catch (CallNotPermittedException open) {
            log.warn("Payment gateway circuit is open; refund {} was not attempted", request.gatewayReference());
            throw new GatewayUnavailableException(request.gatewayReference() + ":refund");
        }
    }

    /** Exposed for health checks and tests; the circuit's own metrics arrive with observability. */
    public CircuitBreaker.State state() {
        return circuitBreaker.getState();
    }
}
