package com.finflow.payment.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Knobs for {@link SimulatedPaymentGateway}. Percentages are deterministic per transaction reference,
 * not random, so a test or a demo can predict an outcome.
 */
@ConfigurationProperties(prefix = "finflow.payment.gateway")
public class GatewayProperties {

    /** Share of transaction references the simulator declines permanently, 0-100. */
    private int declinePercent = 10;

    /** Additional share that fails on the first attempt only, simulating a gateway timeout, 0-100. */
    private int timeoutPercent = 10;

    /**
     * Gateway attempts allowed per payment before an <em>automatic</em> retry is refused. An operator retry of a
     * payment left {@code PENDING} by a dead-lettered event is not bounded by it — see
     * {@code PaymentEntity.prepareOperatorRetry}.
     */
    private int maxAttempts = 3;

    public int getDeclinePercent() {
        return declinePercent;
    }

    public void setDeclinePercent(int declinePercent) {
        this.declinePercent = declinePercent;
    }

    public int getTimeoutPercent() {
        return timeoutPercent;
    }

    public void setTimeoutPercent(int timeoutPercent) {
        this.timeoutPercent = timeoutPercent;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }
}
