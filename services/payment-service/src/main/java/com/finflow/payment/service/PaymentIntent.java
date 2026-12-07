package com.finflow.payment.service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What the Payment Service needs to start a payment. Built either from a {@code TransactionCreated}
 * event or from a manual {@code POST /api/v1/payments/process} request.
 */
public record PaymentIntent(
        UUID transactionId,
        String transactionRef,
        UUID customerId,
        BigDecimal amount,
        String currency
) {
}
