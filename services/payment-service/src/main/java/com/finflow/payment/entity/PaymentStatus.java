package com.finflow.payment.entity;

/**
 * Payment lifecycle owned by the Payment Service.
 *
 * <pre>PENDING → SUCCEEDED | FAILED</pre>
 *
 * A {@code FAILED} payment returns to {@code PENDING} only through an explicit retry, which is a new gateway
 * attempt on the same payment record. A {@code PENDING} payment that the automatic path abandoned (its event
 * was dead-lettered) is recovered the same way, without consuming a budget it already spent.
 */
public enum PaymentStatus {
    PENDING,
    SUCCEEDED,
    FAILED
}
