package com.finflow.payment.gateway;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Normalized answer of the gateway adapter.
 *
 * @param gatewayTransactionId identifier the gateway assigned to an approved charge, null when declined
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GatewayResult(
        boolean approved,
        String failureCode,
        String failureReason,
        String gatewayTransactionId
) {

    public static GatewayResult approved(String gatewayTransactionId) {
        return new GatewayResult(true, null, null, gatewayTransactionId);
    }

    public static GatewayResult declined(String failureCode, String failureReason) {
        return new GatewayResult(false, failureCode, failureReason, null);
    }
}
