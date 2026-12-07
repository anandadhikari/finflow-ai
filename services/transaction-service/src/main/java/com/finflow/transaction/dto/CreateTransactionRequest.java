package com.finflow.transaction.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Request body for {@code POST /api/v1/transactions}. The idempotency key travels in the
 * {@code Idempotency-Key} header, not in this body.
 */
public record CreateTransactionRequest(

        @NotNull(message = "customerId is required")
        UUID customerId,

        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be greater than zero")
        @Digits(integer = 17, fraction = 2,
                message = "amount must fit NUMERIC(19,2): at most 17 integer digits and 2 decimals")
        BigDecimal amount,

        @NotBlank(message = "currency is required")
        @Pattern(regexp = "^[A-Z]{3}$", message = "currency must be a 3-letter ISO code such as INR")
        String currency,

        @NotBlank(message = "paymentMethod is required")
        @Pattern(regexp = "^[A-Z][A-Z_]{1,29}$",
                message = "paymentMethod must be upper-case, for example UPI, CARD or NET_BANKING")
        String paymentMethod
) {
}
