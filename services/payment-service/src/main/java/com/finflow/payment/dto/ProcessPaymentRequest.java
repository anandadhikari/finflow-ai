package com.finflow.payment.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Body of {@code POST /api/v1/payments/process}. It carries a snapshot of the transaction so a payment
 * can be started by hand; the normal path is a {@code TransactionCreated} event.
 */
public record ProcessPaymentRequest(

        @NotNull(message = "transactionId is required")
        UUID transactionId,

        @NotBlank(message = "transactionRef is required")
        @Size(max = 50, message = "transactionRef must be at most 50 characters")
        String transactionRef,

        @NotNull(message = "customerId is required")
        UUID customerId,

        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be greater than zero")
        @Digits(integer = 17, fraction = 2,
                message = "amount must fit NUMERIC(19,2): at most 17 integer digits and 2 decimals")
        BigDecimal amount,

        @NotBlank(message = "currency is required")
        @Pattern(regexp = "^[A-Z]{3}$", message = "currency must be a 3-letter ISO code such as INR")
        String currency
) {
}
