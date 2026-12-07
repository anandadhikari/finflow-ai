package com.finflow.payment.entity;

import com.finflow.payment.exception.InvalidPaymentStateException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The attempt counter is what makes a retry a new gateway attempt. Replaying the attempt that just timed out
 * could only time out again, so a transient failure has to move the counter forward — and stop at the budget.
 */
class PaymentEntityTest {

    private static final int MAX_ATTEMPTS = 3;

    @Test
    void advancesAPendingPaymentToTheNextAttempt() {
        PaymentEntity payment = pendingPayment();

        assertTrue(payment.beginNextAttempt(MAX_ATTEMPTS, Instant.now()));

        assertEquals(2, payment.getAttemptNumber());
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
    }

    @Test
    void refusesToAdvanceOnceTheAttemptBudgetIsSpent() {
        PaymentEntity payment = pendingPayment();
        Instant now = Instant.now();
        assertTrue(payment.beginNextAttempt(MAX_ATTEMPTS, now));
        assertTrue(payment.beginNextAttempt(MAX_ATTEMPTS, now));

        assertFalse(payment.beginNextAttempt(MAX_ATTEMPTS, now));

        assertEquals(MAX_ATTEMPTS, payment.getAttemptNumber());
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
    }

    @Test
    void operatorRetryRecoversAPendingPaymentWhoseBudgetIsSpent() {
        PaymentEntity payment = pendingPayment();
        Instant now = Instant.now();
        assertTrue(payment.beginNextAttempt(MAX_ATTEMPTS, now));
        assertTrue(payment.beginNextAttempt(MAX_ATTEMPTS, now));
        assertFalse(payment.beginNextAttempt(MAX_ATTEMPTS, now));

        payment.prepareOperatorRetry(MAX_ATTEMPTS, now);

        assertEquals(MAX_ATTEMPTS + 1, payment.getAttemptNumber(),
                "the automatic budget must not block the operator recovery path");
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
    }

    @Test
    void operatorRetryOfAFailedPaymentIsStillBoundedByTheBudget() {
        PaymentEntity payment = pendingPayment();
        Instant now = Instant.now();
        assertTrue(payment.beginNextAttempt(MAX_ATTEMPTS, now));
        assertTrue(payment.beginNextAttempt(MAX_ATTEMPTS, now));
        payment.applyResult(false, "CARD_DECLINED", "declined", now);

        assertThrows(InvalidPaymentStateException.class, () -> payment.prepareOperatorRetry(MAX_ATTEMPTS, now));
    }

    @Test
    void refusesToRetryASucceededPayment() {
        PaymentEntity payment = pendingPayment();
        payment.applyResult(true, null, null, Instant.now());

        assertThrows(InvalidPaymentStateException.class,
                () -> payment.prepareOperatorRetry(MAX_ATTEMPTS, Instant.now()));
    }

    @Test
    void refusesToAdvanceASettledPayment() {
        PaymentEntity payment = pendingPayment();
        payment.applyResult(false, "CARD_DECLINED", "declined", Instant.now());

        assertThrows(InvalidPaymentStateException.class,
                () -> payment.beginNextAttempt(MAX_ATTEMPTS, Instant.now()));
    }

    private static PaymentEntity pendingPayment() {
        Instant now = Instant.now();
        return new PaymentEntity(UUID.randomUUID(), "PAY-TEST", UUID.randomUUID(), "TXN-TEST-1",
                UUID.randomUUID(), new BigDecimal("2500.00"), "INR", now);
    }
}
