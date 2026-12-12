package com.finflow.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payload of {@link EventTypes#REFUND_REQUESTED}: the Transaction Service observed a payment settle for a
 * transaction that was already cancelled, so the charge must be compensated.
 *
 * @param transactionId the cancelled transaction
 * @param reason        why compensation is required, stored for the audit trail
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RefundRequestedPayload(
        UUID transactionId,
        String transactionRef,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal amount,
        String currency,
        String reason
) {
}
