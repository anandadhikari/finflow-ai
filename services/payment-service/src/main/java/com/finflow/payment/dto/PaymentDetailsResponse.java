package com.finflow.payment.dto;

import java.util.List;

/** {@code GET /api/v1/payments/{id}}: the payment plus its gateway attempt history. */
public record PaymentDetailsResponse(
        PaymentResponse payment,
        List<PaymentAttemptResponse> attempts
) {
}
