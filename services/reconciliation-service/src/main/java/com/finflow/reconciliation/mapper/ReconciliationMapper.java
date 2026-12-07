package com.finflow.reconciliation.mapper;

import com.finflow.reconciliation.dto.ExceptionResponse;
import com.finflow.reconciliation.dto.ReconciliationResultResponse;
import com.finflow.reconciliation.dto.SettlementBatchResponse;
import com.finflow.reconciliation.entity.ReconciliationExceptionEntity;
import com.finflow.reconciliation.entity.ReconciliationResultEntity;
import com.finflow.reconciliation.entity.SettlementBatchEntity;
import org.springframework.stereotype.Component;

@Component
public class ReconciliationMapper {

    public SettlementBatchResponse toResponse(SettlementBatchEntity entity) {
        return new SettlementBatchResponse(
                entity.getId(),
                entity.getBatchReference(),
                entity.getSource(),
                entity.getBusinessDate(),
                entity.getFileChecksum(),
                entity.getTotalRecords(),
                entity.getMatchedRecords(),
                entity.getUnmatchedRecords(),
                entity.getStatus(),
                entity.getCreatedAt(),
                entity.getCompletedAt());
    }

    public ReconciliationResultResponse toResponse(ReconciliationResultEntity entity) {
        return new ReconciliationResultResponse(
                entity.getId(),
                entity.getTransactionReference(),
                entity.getSettlementRecordId(),
                entity.getMatchStatus(),
                entity.getMismatchReason(),
                entity.getExpectedAmount(),
                entity.getActualAmount(),
                entity.getCreatedAt());
    }

    /** The exception carries its own workflow state; the result supplies the batch and the reference. */
    public ExceptionResponse toResponse(ReconciliationExceptionEntity entity,
                                        ReconciliationResultEntity result) {
        return new ExceptionResponse(
                entity.getId(),
                result.getBatchId(),
                entity.getReconciliationResultId(),
                result.getTransactionReference(),
                result.getMatchStatus(),
                result.getExpectedAmount(),
                result.getActualAmount(),
                result.getMismatchReason(),
                entity.getSeverity(),
                entity.getCategory(),
                entity.getStatus(),
                entity.getAssignedTo(),
                entity.getResolutionNotes(),
                entity.getResolvedBy(),
                entity.getCreatedAt(),
                entity.getResolvedAt());
    }
}
