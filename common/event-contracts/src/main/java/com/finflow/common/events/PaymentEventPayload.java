package com.finflow.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payload of {@link EventTypes#PAYMENT_INITIATED}, {@link EventTypes#PAYMENT_SUCCEEDED} and
 * {@link EventTypes#PAYMENT_FAILED}. The transaction id travels in the payload because the aggregate
 * of a payment event is the payment, while the Kafka record key is the transaction id so every event
 * of one transaction stays in the same partition and in order.
 *
 * @param status        payment status after this event: {@code PENDING}, {@code SUCCEEDED} or {@code FAILED}
 * @param failureCode   gateway failure code when the payment failed, otherwise null
 * @param failureReason human-readable failure reason when the payment failed, otherwise null
 * @param attemptNumber gateway attempt this event describes
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentEventPayload(
        UUID paymentId,
        UUID transactionId,
        String transactionRef,
        String status,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal amount,
        String currency,
        String failureCode,
        String failureReason,
        int attemptNumber
) {
}
