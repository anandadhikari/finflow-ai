package com.finflow.transaction.mapper;

import com.finflow.transaction.dto.TransactionEventResponse;
import com.finflow.transaction.dto.TransactionResponse;
import com.finflow.transaction.entity.TransactionEntity;
import com.finflow.transaction.outbox.OutboxEventEntity;
import org.springframework.stereotype.Component;

@Component
public class TransactionMapper {

    public TransactionResponse toResponse(TransactionEntity entity) {
        return new TransactionResponse(
                entity.getId(),
                entity.getTransactionRef(),
                entity.getCustomerId(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getStatus(),
                entity.getPaymentMethod(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getRefundedAt());
    }

    public TransactionEventResponse toEventResponse(OutboxEventEntity event) {
        return new TransactionEventResponse(
                event.getId(),
                event.getEventType(),
                event.getCreatedAt(),
                event.getPublishedAt(),
                event.getPayload());
    }
}
