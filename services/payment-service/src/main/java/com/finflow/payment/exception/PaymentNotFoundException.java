package com.finflow.payment.exception;

import java.util.UUID;

/** Maps to HTTP 404. */
public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException(UUID id) {
        super("Payment %s was not found".formatted(id));
    }

    public PaymentNotFoundException(String description) {
        super("No %s was found".formatted(description));
    }
}
