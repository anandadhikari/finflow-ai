package com.finflow.payment.gateway;

/**
 * The simulated gateway did not answer. Transient by contract: the event-driven path lets the Kafka
 * error handler retry the whole record, the REST path records a {@code GATEWAY_TIMEOUT} failure so a
 * client is not left waiting.
 */
public class GatewayTimeoutException extends RuntimeException {

    public static final String CODE = "GATEWAY_TIMEOUT";

    public GatewayTimeoutException(String idempotencyKey) {
        super("Gateway did not answer for %s".formatted(idempotencyKey));
    }
}
