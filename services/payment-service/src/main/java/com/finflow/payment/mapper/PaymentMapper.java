package com.finflow.payment.mapper;

import com.finflow.payment.dto.PaymentAttemptResponse;
import com.finflow.payment.dto.PaymentDetailsResponse;
import com.finflow.payment.dto.PaymentResponse;
import com.finflow.payment.entity.PaymentAttemptEntity;
import com.finflow.payment.entity.PaymentEntity;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class PaymentMapper {

    public PaymentResponse toResponse(PaymentEntity entity) {
        return new PaymentResponse(
                entity.getId(),
                entity.getTransactionId(),
                entity.getTransactionRef(),
                entity.getCustomerId(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getGatewayReference(),
                entity.getStatus(),
                entity.getFailureCode(),
                entity.getFailureReason(),
                entity.getAttemptNumber(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getRefundedAt(),
                entity.getRefundReference());
    }

    public PaymentAttemptResponse toAttemptResponse(PaymentAttemptEntity entity) {
        return new PaymentAttemptResponse(
                entity.getAttemptNumber(),
                entity.getStatus(),
                entity.getCreatedAt(),
                entity.getRequestPayload(),
                entity.getResponsePayload());
    }

    public PaymentDetailsResponse toDetails(PaymentEntity entity, List<PaymentAttemptEntity> attempts) {
        return new PaymentDetailsResponse(
                toResponse(entity),
                attempts.stream().map(this::toAttemptResponse).toList());
    }
}
