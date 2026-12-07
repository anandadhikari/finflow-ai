package com.finflow.payment.exception;

import com.finflow.payment.entity.PaymentStatus;

import java.util.UUID;

/** Maps to HTTP 409. */
public class InvalidPaymentStateException extends RuntimeException {

    public InvalidPaymentStateException(UUID id, PaymentStatus current, String action) {
        super("Payment %s is %s and cannot %s".formatted(id, current, action));
    }

    public InvalidPaymentStateException(String message) {
        super(message);
    }
}
