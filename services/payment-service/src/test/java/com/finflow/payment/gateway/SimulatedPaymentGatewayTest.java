package com.finflow.payment.gateway;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulatedPaymentGatewayTest {

    private static final int DECLINE_PERCENT = 10;
    private static final int TIMEOUT_PERCENT = 10;

    private final SimulatedPaymentGateway gateway = new SimulatedPaymentGateway(properties());

    @Test
    void declinesReferencesBelowTheDeclineThreshold() {
        GatewayResult result = gateway.charge(request(referenceWithBucket(b -> b < DECLINE_PERCENT), 1));

        assertTrue(!result.approved());
        assertEquals("CARD_DECLINED", result.failureCode());
    }

    @Test
    void timesOutOnlyOnTheFirstAttemptOfATransientReference() {
        String reference = referenceWithBucket(
                b -> b >= DECLINE_PERCENT && b < DECLINE_PERCENT + TIMEOUT_PERCENT);

        assertThrows(GatewayTimeoutException.class, () -> gateway.charge(request(reference, 1)));
        assertTrue(gateway.charge(request(reference, 2)).approved());
    }

    @Test
    void approvesEverythingAboveTheFailureBandAndIsStableForAReference() {
        GatewayRequest request = request(referenceWithBucket(
                b -> b >= DECLINE_PERCENT + TIMEOUT_PERCENT), 1);

        GatewayResult first = gateway.charge(request);
        GatewayResult second = gateway.charge(request);

        assertTrue(first.approved());
        assertEquals(first, second);
        assertEquals(request.gatewayReference() + "-A1", first.gatewayTransactionId());
    }

    @Test
    void usesTheAttemptNumberInTheGatewayIdempotencyKey() {
        assertEquals("PAY-TEST:1", request("PAY-TEST", 1).idempotencyKey());
        assertEquals("PAY-TEST:2", request("PAY-TEST", 2).idempotencyKey());
    }

    private static GatewayRequest request(String reference, int attempt) {
        return new GatewayRequest(reference, reference, new BigDecimal("2500.00"), "INR", attempt);
    }

    /** Finds a transaction reference whose stable hash lands in the requested bucket. */
    private static String referenceWithBucket(java.util.function.IntPredicate matches) {
        for (int i = 0; i < 10_000; i++) {
            String candidate = "TXN-TEST-" + i;
            if (matches.test(Math.floorMod(candidate.hashCode(), 100))) {
                return candidate;
            }
        }
        throw new IllegalStateException("No reference found for the requested bucket");
    }

    private static GatewayProperties properties() {
        GatewayProperties properties = new GatewayProperties();
        properties.setDeclinePercent(DECLINE_PERCENT);
        properties.setTimeoutPercent(TIMEOUT_PERCENT);
        properties.setMaxAttempts(3);
        return properties;
    }
}
