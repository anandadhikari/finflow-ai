package com.finflow.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payload of a {@link EventTypes#TRANSACTION_CREATED} event: everything a consumer needs to start a
 * payment without calling back into the Transaction Service.
 *
 * <p>{@code amount} is serialized as a JSON string so consumers parse it as {@link BigDecimal}
 * instead of a floating point number.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TransactionCreatedPayload(
        UUID transactionId,
        String transactionRef,
        UUID customerId,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal amount,
        String currency,
        String paymentMethod
) {
}
