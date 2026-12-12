package com.finflow.reconciliation.event;

import com.finflow.common.events.EventTypes;
import com.finflow.common.events.KafkaTopics;
import com.finflow.common.events.ReconciliationExceptionOpenedPayload;
import com.finflow.common.events.SettlementBatchCompletedPayload;
import com.finflow.common.events.TraceContext;
import com.finflow.reconciliation.entity.ReconciliationExceptionEntity;
import com.finflow.reconciliation.entity.ReconciliationResultEntity;
import com.finflow.reconciliation.entity.SettlementBatchEntity;
import com.finflow.reconciliation.outbox.OutboxMessage;
import com.finflow.reconciliation.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Turns reconciliation outcomes into outbox events. Called inside the transaction that completed the batch, so an
 * exception and the event announcing it commit together.
 *
 * <p>Records are keyed by transaction reference: every event about one transaction stays in the same partition and
 * in order. The aggregate of the event is the exception.
 */
@Component
public class ReconciliationEventPublisher {

    private final OutboxWriter outboxWriter;

    public ReconciliationEventPublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    /** Announces the completed batch totals, including a run that opened no exceptions. */
    public void batchCompleted(SettlementBatchEntity batch,
                               int exceptionsOpened,
                               TraceContext trace,
                               Instant occurredAt) {
        outboxWriter.append(
                new OutboxMessage(
                        KafkaTopics.SETTLEMENT_EVENTS,
                        batch.getBatchReference(),
                        batch.getId(),
                        EventTypes.SETTLEMENT_BATCH_COMPLETED,
                        new SettlementBatchCompletedPayload(
                                batch.getId(),
                                batch.getBatchReference(),
                                batch.getSource(),
                                batch.getBusinessDate(),
                                batch.getTotalRecords(),
                                batch.getMatchedRecords(),
                                batch.getUnmatchedRecords(),
                                exceptionsOpened)),
                trace,
                occurredAt);
    }

    public void exceptionOpened(ReconciliationExceptionEntity exception,
                                ReconciliationResultEntity result,
                                SettlementBatchEntity batch,
                                TraceContext trace,
                                Instant occurredAt) {
        outboxWriter.append(
                new OutboxMessage(
                        KafkaTopics.RECONCILIATION_EVENTS,
                        result.getTransactionReference(),
                        exception.getId(),
                        EventTypes.RECONCILIATION_EXCEPTION_OPENED,
                        new ReconciliationExceptionOpenedPayload(
                                exception.getId(),
                                batch.getId(),
                                batch.getBatchReference(),
                                result.getId(),
                                result.getTransactionReference(),
                                exception.getCategory(),
                                exception.getSeverity().name(),
                                result.getExpectedAmount(),
                                result.getActualAmount())),
                trace,
                occurredAt);
    }
}
