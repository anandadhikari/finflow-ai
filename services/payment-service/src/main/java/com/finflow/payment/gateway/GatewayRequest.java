package com.finflow.payment.gateway;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;

/**
 * One charge request sent to the gateway.
 *
 * @param gatewayReference stable reference of the payment; the gateway uses it together with the
 *                         attempt number as its idempotency key
 * @param attemptNumber    1 for the first charge, incremented on every retry
 */
public record GatewayRequest(
        String gatewayReference,
        String transactionRef,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal amount,
        String currency,
        int attemptNumber
) {

    /** Idempotency key the gateway sees; a replay of the same attempt is not charged twice. */
    public String idempotencyKey() {
        return gatewayReference + ":" + attemptNumber;
    }
}
