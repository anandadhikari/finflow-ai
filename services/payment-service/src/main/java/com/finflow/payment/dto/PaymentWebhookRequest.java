package com.finflow.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/payments/webhooks}: a simulated gateway callback for a payment that is
 * still pending.
 */
public record PaymentWebhookRequest(

        @NotBlank(message = "gatewayReference is required")
        @Size(max = 64, message = "gatewayReference must be at most 64 characters")
        String gatewayReference,

        @NotBlank(message = "status is required")
        @Pattern(regexp = "^(SUCCEEDED|FAILED)$", message = "status must be SUCCEEDED or FAILED")
        String status,

        @Size(max = 50, message = "failureCode must be at most 50 characters")
        String failureCode,

        @Size(max = 255, message = "failureReason must be at most 255 characters")
        String failureReason
) {
}
