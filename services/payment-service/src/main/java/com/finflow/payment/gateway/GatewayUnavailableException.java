package com.finflow.payment.gateway;

/**
 * The gateway was not called because the circuit breaker is open.
 *
 * <p>This is an infrastructure condition, not a payment outcome: nothing is known about the charge, so a
 * caller must not record it as a decline or settle the payment. The event-driven path lets the Kafka error
 * handler retry the record and the REST path answers {@code 503} so the caller can try again later.
 */
public class GatewayUnavailableException extends RuntimeException {

    /** Failure code recorded for the attempt when the dependency is known to be down. */
    public static final String CODE = "GATEWAY_UNAVAILABLE";

    public GatewayUnavailableException(String idempotencyKey) {
        super("The payment gateway is unavailable; charge %s was not attempted".formatted(idempotencyKey));
    }
}
