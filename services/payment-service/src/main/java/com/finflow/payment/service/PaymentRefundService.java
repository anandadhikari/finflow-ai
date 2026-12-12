package com.finflow.payment.service;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.RefundRequestedPayload;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.gateway.GatewayRequest;
import com.finflow.payment.gateway.PaymentGatewayClient;
import com.finflow.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Compensates a charge that settled after its transaction was cancelled.
 *
 * <p>The refund adapter is called <em>outside</em> the database transaction; only its answer is persisted, in the
 * same local transaction as the {@code PaymentRefunded} outbox event and the dedupe marker. A redelivered
 * request for an already refunded payment is acknowledged without calling the adapter again.
 */
@Service
public class PaymentRefundService {

    private static final Logger log = LoggerFactory.getLogger(PaymentRefundService.class);

    private final PaymentRepository repository;
    private final PaymentGatewayClient gateway;
    private final PaymentStateWriter stateWriter;

    public PaymentRefundService(PaymentRepository repository,
                                PaymentGatewayClient gateway,
                                PaymentStateWriter stateWriter) {
        this.repository = repository;
        this.gateway = gateway;
        this.stateWriter = stateWriter;
    }

    public void refund(DomainEvent event) {
        RefundRequestedPayload payload =
                DomainEventMapper.readPayload(event.payload(), RefundRequestedPayload.class);
        Optional<PaymentEntity> stored = repository.findByTransactionId(payload.transactionId());
        if (stored.isEmpty()) {
            // No payment means nothing was charged, so there is nothing to compensate. This should not happen
            // for a RefundRequested produced from a PaymentSucceeded event; record it and move on.
            log.warn("Refund requested for transaction {} without a payment (event {})",
                    payload.transactionId(), event.eventId());
            stateWriter.markProcessed(event);
            return;
        }

        PaymentEntity payment = stored.get();
        if (payment.getStatus() == PaymentStatus.REFUNDED) {
            stateWriter.markProcessed(event);
            return;
        }
        if (payment.getStatus() != PaymentStatus.SUCCEEDED) {
            // RefundRequested is emitted only for a PaymentSucceeded event, which is written after the payment
            // is SUCCEEDED. Anything else is an invariant violation, so let the error handler retry and dead-letter
            // it instead of silently leaving a charge uncompensated.
            throw new IllegalStateException("Refund requested for payment %s in status %s"
                    .formatted(payment.getId(), payment.getStatus()));
        }

        GatewayRequest request = new GatewayRequest(
                payment.getGatewayReference(),
                payment.getTransactionRef(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getAttemptNumber());
        String refundReference = gateway.refund(request);
        stateWriter.settleRefund(event, payment, refundReference);
        log.info("Payment {} refunded with reference {}", payment.getId(), refundReference);
    }
}
