package com.finflow.payment.service;

import com.finflow.common.events.DomainEvent;
import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.TraceContext;
import com.finflow.payment.dto.PaymentWebhookRequest;
import com.finflow.payment.entity.PaymentAttemptEntity;
import com.finflow.payment.entity.PaymentAttemptStatus;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.event.PaymentEventPublisher;
import com.finflow.payment.event.ProcessedEventRepository;
import com.finflow.payment.exception.PaymentNotFoundException;
import com.finflow.payment.gateway.GatewayProperties;
import com.finflow.payment.gateway.GatewayRequest;
import com.finflow.payment.gateway.GatewayResult;
import com.finflow.payment.repository.PaymentAttemptRepository;
import com.finflow.payment.repository.PaymentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * All transactional writes of the Payment Service live here.
 *
 * <p>Gateway calls never run inside these methods: an external call inside a database transaction holds
 * connections and locks for the length of someone else's timeout.
 */
@Component
public class PaymentStateWriter {

    private final PaymentRepository repository;
    private final PaymentAttemptRepository attempts;
    private final ProcessedEventRepository processedEvents;
    private final PaymentEventPublisher eventPublisher;
    private final PaymentRowWriter rowWriter;
    private final GatewayProperties gatewayProperties;
    private final Clock clock;
    private final String consumerGroup;

    public PaymentStateWriter(PaymentRepository repository,
                              PaymentAttemptRepository attempts,
                              ProcessedEventRepository processedEvents,
                              PaymentEventPublisher eventPublisher,
                              PaymentRowWriter rowWriter,
                              GatewayProperties gatewayProperties,
                              Clock clock,
                              @Value("${finflow.kafka.consumer-group}") String consumerGroup) {
        this.repository = repository;
        this.attempts = attempts;
        this.processedEvents = processedEvents;
        this.eventPublisher = eventPublisher;
        this.rowWriter = rowWriter;
        this.gatewayProperties = gatewayProperties;
        this.clock = clock;
        this.consumerGroup = consumerGroup;
    }

    /**
     * Returns the payment for a transaction, creating it when this is the first delivery. A concurrent
     * duplicate loses the unique constraint on {@code transaction_id} and is answered with the winner's
     * row, so one transaction can never get two payments.
     */
    public PaymentEntity ensurePayment(PaymentIntent intent, TraceContext trace) {
        return repository.findByTransactionId(intent.transactionId()).orElseGet(() -> {
            try {
                return rowWriter.create(intent, trace);
            } catch (DataIntegrityViolationException conflict) {
                return repository.findByTransactionId(intent.transactionId())
                        .orElseThrow(() -> conflict);
            }
        });
    }

    /**
     * Applies a gateway answer and records the dedupe marker in the same transaction, so redelivery of
     * an already applied event can never charge or settle twice.
     */
    @Transactional
    public PaymentEntity settleFromEvent(DomainEvent event,
                                         PaymentEntity payment,
                                         GatewayRequest request,
                                         GatewayResult result) {
        processedEvents.insertIfAbsent(event.eventId(), consumerGroup, event.eventType(), Instant.now(clock));
        return settle(payment, request, result, event.trace());
    }

    /** Applies a gateway answer for a REST-initiated charge or retry. */
    @Transactional
    public PaymentEntity settle(PaymentEntity payment,
                                GatewayRequest request,
                                GatewayResult result,
                                TraceContext trace) {
        Instant now = Instant.now(clock);
        PaymentEntity managed = repository.findById(payment.getId())
                .orElseThrow(() -> new PaymentNotFoundException(payment.getId()));

        if (managed.getStatus() != PaymentStatus.PENDING) {
            return managed;
        }

        managed.applyResult(result.approved(), result.failureCode(), result.failureReason(), now);
        attempts.save(new PaymentAttemptEntity(
                UUID.randomUUID(),
                managed.getId(),
                request.attemptNumber(),
                DomainEventMapper.toPayload(request),
                DomainEventMapper.toPayload(result),
                result.approved() ? PaymentAttemptStatus.SUCCEEDED : PaymentAttemptStatus.FAILED,
                now));
        PaymentEntity stored = repository.saveAndFlush(managed);

        if (result.approved()) {
            eventPublisher.paymentSucceeded(stored, trace, now);
        } else {
            eventPublisher.paymentFailed(stored, trace, now);
        }
        return stored;
    }

    /**
     * Persists a refund confirmed by the adapter, its {@code PaymentRefunded} outbox event and the dedupe marker
     * in one local transaction. A redelivery that reaches an already refunded payment writes nothing new.
     */
    @Transactional
    public PaymentEntity settleRefund(DomainEvent event, PaymentEntity payment, String refundReference) {
        Instant now = Instant.now(clock);
        PaymentEntity managed = repository.findById(payment.getId())
                .orElseThrow(() -> new PaymentNotFoundException(payment.getId()));
        processedEvents.insertIfAbsent(event.eventId(), consumerGroup, event.eventType(), now);
        if (managed.getStatus() == PaymentStatus.REFUNDED) {
            return managed;
        }
        managed.refund(refundReference, now);
        PaymentEntity stored = repository.saveAndFlush(managed);
        eventPublisher.paymentRefunded(stored, event.trace(), now);
        return stored;
    }

    /**
     * Records a transient gateway failure without settling the payment.
     *
     * <p>The attempt row documents what happened, the payment stays {@code PENDING}, and the attempt number
     * advances so the retry is a new charge: replaying attempt 1 of a request that timed out could only time
     * out again. The dedupe marker is deliberately <em>not</em> written — the event has to be delivered again.
     */
    @Transactional
    public PaymentEntity recordTransientFailure(PaymentEntity payment,
                                                GatewayRequest request,
                                                String failureCode,
                                                String failureReason) {
        Instant now = Instant.now(clock);
        PaymentEntity managed = repository.findById(payment.getId())
                .orElseThrow(() -> new PaymentNotFoundException(payment.getId()));
        if (managed.getStatus() != PaymentStatus.PENDING) {
            return managed;
        }

        if (!managed.beginNextAttempt(gatewayProperties.getMaxAttempts(), now)) {
            // Budget spent: record nothing further, stay pending and let the caller dead-letter the event.
            return managed;
        }

        GatewayResult failure = GatewayResult.declined(failureCode, failureReason);
        attempts.save(new PaymentAttemptEntity(
                UUID.randomUUID(),
                managed.getId(),
                request.attemptNumber(),
                DomainEventMapper.toPayload(request),
                DomainEventMapper.toPayload(failure),
                PaymentAttemptStatus.FAILED,
                now));
        return repository.saveAndFlush(managed);
    }

    /** Marks an event as handled when it is not relevant to this service. */
    @Transactional
    public void markProcessed(DomainEvent event) {
        processedEvents.insertIfAbsent(event.eventId(), consumerGroup, event.eventType(), Instant.now(clock));
    }

    /**
     * Prepares an operator-requested retry: a {@code FAILED} payment within its budget, or a {@code PENDING}
     * payment that the automatic path left behind (for example after its event was dead-lettered).
     */
    @Transactional
    public PaymentEntity prepareRetry(UUID paymentId) {
        PaymentEntity payment = repository.findById(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
        payment.prepareOperatorRetry(gatewayProperties.getMaxAttempts(), Instant.now(clock));
        return repository.saveAndFlush(payment);
    }

    /**
     * Applies a simulated gateway callback. Replaying the same callback is harmless: an already settled
     * payment is returned unchanged.
     */
    @Transactional
    public PaymentEntity settleFromWebhook(PaymentWebhookRequest callback, TraceContext trace) {
        PaymentEntity payment = repository.findByGatewayReference(callback.gatewayReference())
                .orElseThrow(() -> new PaymentNotFoundException(
                        "payment with gateway reference " + callback.gatewayReference()));
        if (payment.getStatus() != PaymentStatus.PENDING) {
            return payment;
        }

        GatewayRequest request = new GatewayRequest(
                payment.getGatewayReference(),
                payment.getTransactionRef(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getAttemptNumber());
        GatewayResult result = "SUCCEEDED".equals(callback.status())
                ? GatewayResult.approved(payment.getGatewayReference() + "-CB")
                : GatewayResult.declined(callback.failureCode(), callback.failureReason());
        return settle(payment, request, result, trace);
    }
}
