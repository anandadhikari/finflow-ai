package com.finflow.payment.gateway;

import org.springframework.stereotype.Component;

/**
 * Deterministic stand-in for a card/UPI gateway. No randomness: the outcome for a transaction
 * reference is derived from a stable hash of it, so the same reference always behaves the same way and
 * tests and demos are repeatable.
 *
 * <pre>
 * bucket 0 .. declinePercent-1                     → declined (permanent)
 * bucket declinePercent .. +timeoutPercent-1 on 1st attempt → timeout (transient)
 * otherwise                                        → approved
 * </pre>
 */
@Component
public class SimulatedPaymentGateway {

    private static final String DECLINE_CODE = "CARD_DECLINED";
    private static final String DECLINE_REASON = "Simulated issuer declined the payment";

    private final GatewayProperties properties;

    public SimulatedPaymentGateway(GatewayProperties properties) {
        this.properties = properties;
    }

    public GatewayResult charge(GatewayRequest request) {
        int bucket = Math.floorMod(request.transactionRef().hashCode(), 100);

        if (bucket < properties.getDeclinePercent()) {
            return GatewayResult.declined(DECLINE_CODE, DECLINE_REASON);
        }
        if (request.attemptNumber() == 1
                && bucket < properties.getDeclinePercent() + properties.getTimeoutPercent()) {
            throw new GatewayTimeoutException(request.idempotencyKey());
        }
        return GatewayResult.approved(request.gatewayReference() + "-A" + request.attemptNumber());
    }

    /**
     * Compensates an approved charge. The reference is derived from the payment's gateway reference, so a
     * redelivered refund returns the same credit instead of creating a second one.
     */
    public String refund(GatewayRequest request) {
        return request.gatewayReference() + "-R";
    }
}
