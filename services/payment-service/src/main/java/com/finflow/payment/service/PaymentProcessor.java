package com.finflow.payment.service;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.TraceContext;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.gateway.GatewayRequest;
import com.finflow.payment.gateway.GatewayResult;
import com.finflow.payment.gateway.GatewayTimeoutException;
import com.finflow.payment.gateway.PaymentGatewayClient;
import org.springframework.stereotype.Component;

/**
 * Charges a pending payment and persists the answer. Deliberately not transactional: the gateway call
 * happens outside the database transaction.
 */
@Component
public class PaymentProcessor {

    private final PaymentGatewayClient gateway;
    private final PaymentStateWriter stateWriter;

    public PaymentProcessor(PaymentGatewayClient gateway, PaymentStateWriter stateWriter) {
        this.gateway = gateway;
        this.stateWriter = stateWriter;
    }

    /**
     * Event-driven charge. Only a gateway answer settles a payment.
     *
     * <p>A timeout records the failed attempt, advances the attempt number and retries <em>inside this
     * delivery</em> until the answer is definitive or the attempt budget is spent: replaying attempt 1 of a
     * request that timed out can only time out again, and handing every timeout to the Kafka error handler
     * would park the partition for 2 s per event — measured as a growing consumer lag under load. What escapes
     * this loop (the budget is spent, or the circuit is open and nothing was charged) goes to the Kafka retry
     * and then {@code transaction-events.DLT}, with the payment left {@code PENDING} — never {@code FAILED} for
     * an infrastructure reason.
     */
    public PaymentEntity chargeForEvent(DomainEvent event, PaymentEntity payment) {
        PaymentEntity current = payment;
        GatewayRequest request = requestFor(current);
        while (true) {
            try {
                return stateWriter.settleFromEvent(event, current, request, gateway.charge(request));
            } catch (GatewayTimeoutException timeout) {
                PaymentEntity advanced = stateWriter.recordTransientFailure(current, request,
                        GatewayTimeoutException.CODE, "The simulated gateway did not answer in time");
                if (advanced.getAttemptNumber() <= request.attemptNumber()) {
                    // Budget spent: Kafka retries this record (2 s, bounded) and then dead-letters it while the
                    // payment stays PENDING. Nothing is settled on an infrastructure failure.
                    throw timeout;
                }
                current = advanced;
                request = requestFor(current);
            }
        }
    }

    /**
     * REST charge or retry. A timeout is recorded as a {@code GATEWAY_TIMEOUT} failure instead of an
     * unanswered request, so the caller always gets the payment's real state and can call the retry
     * endpoint. An open circuit is not recorded here: nothing was charged, so {@link GatewayUnavailableException}
     * propagates and the API answers {@code 503}.
     */
    public PaymentEntity charge(PaymentEntity payment, TraceContext trace) {
        GatewayRequest request = requestFor(payment);
        GatewayResult result;
        try {
            result = gateway.charge(request);
        } catch (GatewayTimeoutException timeout) {
            result = GatewayResult.declined(GatewayTimeoutException.CODE,
                    "The simulated gateway did not answer in time");
        }
        return stateWriter.settle(payment, request, result, trace);
    }

    private static GatewayRequest requestFor(PaymentEntity payment) {
        return new GatewayRequest(
                payment.getGatewayReference(),
                payment.getTransactionRef(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getAttemptNumber());
    }
}
