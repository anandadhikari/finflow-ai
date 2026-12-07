package com.finflow.reconciliation.engine;

import com.finflow.reconciliation.entity.InternalTransactionEntity;

import java.math.BigDecimal;

/** The fields the internal-transaction projection contributes to matching. */
public record InternalTransactionView(
        String transactionReference,
        BigDecimal amount,
        String currency,
        String status
) {

    public static InternalTransactionView of(InternalTransactionEntity entity) {
        return new InternalTransactionView(
                entity.getTransactionRef(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getStatus());
    }

    public boolean settled() {
        return InternalTransactionEntity.SETTLED_STATUS.equals(status);
    }
}
