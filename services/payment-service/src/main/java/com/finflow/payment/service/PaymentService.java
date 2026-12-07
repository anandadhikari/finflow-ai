package com.finflow.payment.service;

import com.finflow.common.events.TraceContext;
import com.finflow.payment.dto.PaymentDetailsResponse;
import com.finflow.payment.dto.PaymentResponse;
import com.finflow.payment.dto.PaymentWebhookRequest;
import com.finflow.payment.dto.ProcessPaymentRequest;
import com.finflow.payment.entity.PaymentEntity;
import com.finflow.payment.entity.PaymentStatus;
import com.finflow.payment.exception.PaymentNotFoundException;
import com.finflow.payment.mapper.PaymentMapper;
import com.finflow.payment.repository.PaymentAttemptRepository;
import com.finflow.payment.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository repository;
    private final PaymentAttemptRepository attempts;
    private final PaymentStateWriter stateWriter;
    private final PaymentProcessor processor;
    private final PaymentMapper mapper;

    public PaymentService(PaymentRepository repository,
                          PaymentAttemptRepository attempts,
                          PaymentStateWriter stateWriter,
                          PaymentProcessor processor,
                          PaymentMapper mapper) {
        this.repository = repository;
        this.attempts = attempts;
        this.stateWriter = stateWriter;
        this.processor = processor;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PaymentDetailsResponse get(UUID id) {
        PaymentEntity payment = repository.findById(id)
                .orElseThrow(() -> new PaymentNotFoundException(id));
        return mapper.toDetails(payment, attempts.findByPaymentIdOrderByAttemptNumberAsc(id));
    }

    /**
     * Starts a payment by hand. An existing payment for the same transaction is reused, so calling this
     * twice cannot charge twice.
     */
    public PaymentResponse process(ProcessPaymentRequest request) {
        PaymentIntent intent = new PaymentIntent(
                request.transactionId(),
                request.transactionRef(),
                request.customerId(),
                request.amount(),
                request.currency());
        PaymentEntity payment = stateWriter.ensurePayment(intent, TraceContext.random());
        if (payment.getStatus() != PaymentStatus.PENDING) {
            return mapper.toResponse(payment);
        }
        return mapper.toResponse(processor.charge(payment, TraceContext.random()));
    }

    public PaymentResponse retry(UUID id) {
        PaymentEntity payment = stateWriter.prepareRetry(id);
        return mapper.toResponse(processor.charge(payment, TraceContext.random()));
    }

    public PaymentResponse webhook(PaymentWebhookRequest callback) {
        return mapper.toResponse(stateWriter.settleFromWebhook(callback, TraceContext.random()));
    }
}
