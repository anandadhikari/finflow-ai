package com.finflow.payment.service;

import com.finflow.common.events.TraceContext;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.event.PaymentEventPublisher;
import com.finflow.payment.repository.PaymentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Inserts the pending payment and its {@code PaymentInitiated} outbox event in one transaction.
 * Kept as its own bean so {@link PaymentStateWriter} can catch the unique-constraint race outside a
 * failed transaction.
 */
@Component
public class PaymentRowWriter {

    private static final int REFERENCE_RANDOM_LENGTH = 16;

    private final PaymentRepository repository;
    private final PaymentEventPublisher eventPublisher;
    private final Clock clock;

    public PaymentRowWriter(PaymentRepository repository,
                            PaymentEventPublisher eventPublisher,
                            Clock clock) {
        this.repository = repository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional
    public PaymentEntity create(PaymentIntent intent, TraceContext trace) {
        Instant now = Instant.now(clock);
        PaymentEntity payment = new PaymentEntity(
                UUID.randomUUID(),
                nextGatewayReference(),
                intent.transactionId(),
                intent.transactionRef(),
                intent.customerId(),
                intent.amount(),
                intent.currency(),
                now);
        // flush here so uq_payments_transaction is checked inside this transaction
        PaymentEntity stored = repository.saveAndFlush(payment);
        eventPublisher.paymentInitiated(stored, trace, now);
        return stored;
    }

    private static String nextGatewayReference() {
        String random = UUID.randomUUID().toString().replace("-", "");
        return "PAY-" + random.substring(0, REFERENCE_RANDOM_LENGTH).toUpperCase(Locale.ROOT);
    }
}
