package com.finflow.payment.controller;

import com.finflow.payment.dto.PaymentDetailsResponse;
import com.finflow.payment.dto.PaymentResponse;
import com.finflow.payment.dto.PaymentWebhookRequest;
import com.finflow.payment.dto.ProcessPaymentRequest;
import com.finflow.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments", description = "Start, inspect, retry and settle payments")
public class PaymentController {

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @PostMapping("/process")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Start a payment",
            description = "Normally driven by a TransactionCreated event. An existing payment for the "
                    + "transaction is returned instead of charging twice.")
    public PaymentResponse process(@Valid @RequestBody ProcessPaymentRequest request) {
        return service.process(request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a payment with its gateway attempt history")
    public PaymentDetailsResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Retry a payment as an operator",
            description = "Charges the payment again on a new gateway attempt. A FAILED payment is bounded by "
                    + "the attempt budget; a PENDING payment is the recovery path for one whose event was "
                    + "dead-lettered, and its budget was spent by the automatic path, so it is not bounded. "
                    + "A SUCCEEDED payment answers 409.")
    public PaymentResponse retry(@PathVariable UUID id) {
        return service.retry(id);
    }

    @PostMapping("/webhooks")
    @Operation(summary = "Simulated gateway callback",
            description = "Settles a PENDING payment. Replaying the same callback returns the settled "
                    + "payment unchanged.")
    public PaymentResponse webhook(@Valid @RequestBody PaymentWebhookRequest callback) {
        return service.webhook(callback);
    }
}
