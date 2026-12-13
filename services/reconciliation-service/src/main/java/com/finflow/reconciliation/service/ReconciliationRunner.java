package com.finflow.reconciliation.service;

import com.finflow.common.events.TraceContext;
import com.finflow.reconciliation.dto.ReconciliationSummaryResponse;
import com.finflow.reconciliation.engine.InternalTransactionView;
import com.finflow.reconciliation.engine.MatchFinding;
import com.finflow.reconciliation.engine.SettlementMatcher;
import com.finflow.reconciliation.engine.SettlementRecordView;
import com.finflow.reconciliation.entity.BatchStatus;
import com.finflow.reconciliation.entity.ExceptionSeverity;
import com.finflow.reconciliation.entity.InternalTransactionEntity;
import com.finflow.reconciliation.entity.MatchStatus;
import com.finflow.reconciliation.entity.ReconciliationExceptionEntity;
import com.finflow.reconciliation.entity.ReconciliationResultEntity;
import com.finflow.reconciliation.entity.SettlementBatchEntity;
import com.finflow.reconciliation.entity.SettlementRecordEntity;
import com.finflow.reconciliation.event.ReconciliationEventPublisher;
import com.finflow.reconciliation.exception.SettlementBatchNotFoundException;
import com.finflow.reconciliation.repository.InternalTransactionRepository;
import com.finflow.reconciliation.repository.ReconciliationExceptionRepository;
import com.finflow.reconciliation.repository.ReconciliationResultRepository;
import com.finflow.reconciliation.repository.SettlementBatchRepository;
import com.finflow.reconciliation.repository.SettlementRecordRepository;
import com.finflow.observability.TraceContexts;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs one settlement batch through the deterministic matcher.
 *
 * <p>The batch row is locked for the run, results and exceptions are written in the same transaction that
 * marks the batch {@code COMPLETED}, and a batch that is already completed returns its stored summary
 * instead of reconciling again. Re-running therefore never duplicates results or exceptions.
 */
@Service
public class ReconciliationRunner {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationRunner.class);

    private final SettlementBatchRepository batches;
    private final SettlementRecordRepository records;
    private final InternalTransactionRepository internalTransactions;
    private final ReconciliationResultRepository results;
    private final ReconciliationExceptionRepository exceptions;
    private final SettlementMatcher matcher;
    private final ReconciliationQueryService queryService;
    private final ReconciliationEventPublisher eventPublisher;
    private final Tracer tracer;
    private final Clock clock;

    public ReconciliationRunner(SettlementBatchRepository batches,
                                SettlementRecordRepository records,
                                InternalTransactionRepository internalTransactions,
                                ReconciliationResultRepository results,
                                ReconciliationExceptionRepository exceptions,
                                SettlementMatcher matcher,
                                ReconciliationQueryService queryService,
                                ReconciliationEventPublisher eventPublisher,
                                ObjectProvider<Tracer> tracers,
                                Clock clock) {
        this.batches = batches;
        this.records = records;
        this.internalTransactions = internalTransactions;
        this.results = results;
        this.exceptions = exceptions;
        this.matcher = matcher;
        this.queryService = queryService;
        this.eventPublisher = eventPublisher;
        this.tracer = tracers.getIfAvailable(() -> Tracer.NOOP);
        this.clock = clock;
    }

    @Transactional
    public ReconciliationSummaryResponse run(UUID batchId) {
        SettlementBatchEntity batch = batches.lockById(batchId)
                .orElseThrow(() -> new SettlementBatchNotFoundException(batchId));

        if (batch.getStatus() == BatchStatus.COMPLETED) {
            return summary(batch, 0L);
        }

        List<SettlementRecordEntity> settlementRecords =
                records.findByBatchIdOrderByExternalReferenceAsc(batchId);
        List<MatchFinding> findings = matcher.match(
                toViews(settlementRecords),
                internalByReference(settlementRecords),
                settledInternalFor(batch));

        Instant now = Instant.now(clock);
        List<ReconciliationResultEntity> resultRows = findings.stream()
                .map(finding -> new ReconciliationResultEntity(
                        UUID.randomUUID(),
                        batchId,
                        finding.settlementRecordId(),
                        finding.transactionReference(),
                        finding.status(),
                        finding.reason(),
                        finding.expectedAmount(),
                        finding.actualAmount(),
                        now))
                .toList();
        results.saveAll(resultRows);

        List<ReconciliationExceptionEntity> exceptionRows = saveExceptions(findings, resultRows, now);
        int matched = (int) findings.stream()
                .filter(finding -> finding.status() == MatchStatus.MATCHED)
                .count();
        batch.complete(settlementRecords.size(), matched, now);
        batches.saveAndFlush(batch);

        TraceContext trace = TraceContexts.currentOrDefault(tracer);
        publishExceptionEvents(exceptionRows, resultRows, batch, trace, now);
        eventPublisher.batchCompleted(batch, exceptionRows.size(), trace, now);

        log.info("Reconciled batch {} ({}): {} of {} records matched, {} exceptions",
                batch.getBatchReference(), batchId, matched, settlementRecords.size(), exceptionRows.size());
        return summary(batch, exceptionRows.size());
    }

    private List<ReconciliationExceptionEntity> saveExceptions(List<MatchFinding> findings,
                                                               List<ReconciliationResultEntity> resultRows,
                                                               Instant now) {
        List<ReconciliationExceptionEntity> exceptionRows = new ArrayList<>();
        for (int index = 0; index < findings.size(); index++) {
            MatchFinding finding = findings.get(index);
            if (finding.status() == MatchStatus.MATCHED) {
                continue;
            }
            exceptionRows.add(new ReconciliationExceptionEntity(
                    UUID.randomUUID(),
                    resultRows.get(index).getId(),
                    ExceptionSeverity.forMatchStatus(finding.status()),
                    finding.status().name(),
                    now));
        }
        exceptions.saveAll(exceptionRows);
        return exceptionRows;
    }

    /** Announces every exception in the same transaction that opened it, through the outbox. */
    private void publishExceptionEvents(List<ReconciliationExceptionEntity> exceptionRows,
                                        List<ReconciliationResultEntity> resultRows,
                                        SettlementBatchEntity batch,
                                        TraceContext trace,
                                        Instant now) {
        if (exceptionRows.isEmpty()) {
            return;
        }
        Map<UUID, ReconciliationResultEntity> resultById = resultRows.stream()
                .collect(Collectors.toMap(ReconciliationResultEntity::getId, Function.identity()));
        for (ReconciliationExceptionEntity exception : exceptionRows) {
            eventPublisher.exceptionOpened(
                    exception,
                    resultById.get(exception.getReconciliationResultId()),
                    batch,
                    trace,
                    now);
        }
    }

    private ReconciliationSummaryResponse summary(SettlementBatchEntity batch, long exceptionsCreated) {
        return new ReconciliationSummaryResponse(
                batch.getId(),
                batch.getBatchReference(),
                batch.getStatus(),
                batch.getTotalRecords(),
                batch.getMatchedRecords(),
                batch.getUnmatchedRecords(),
                exceptionsCreated,
                queryService.findingsByStatus(batch.getId()),
                batch.getCompletedAt());
    }

    private static List<SettlementRecordView> toViews(List<SettlementRecordEntity> records) {
        return records.stream()
                .map(record -> new SettlementRecordView(
                        record.getId(),
                        record.getExternalReference(),
                        record.getTransactionReference(),
                        record.getAmount(),
                        record.getCurrency(),
                        record.getSettlementStatus()))
                .toList();
    }

    /**
     * Looks the batch's references up across all dates: a settlement recorded today may reference a
     * transaction created yesterday.
     */
    private Map<String, InternalTransactionView> internalByReference(List<SettlementRecordEntity> records) {
        Set<String> references = records.stream()
                .map(SettlementRecordEntity::getTransactionReference)
                .collect(Collectors.toSet());
        if (references.isEmpty()) {
            return Map.of();
        }
        return internalTransactions.findByTransactionRefIn(references).stream()
                .map(InternalTransactionView::of)
                .collect(Collectors.toMap(InternalTransactionView::transactionReference, Function.identity()));
    }

    /** Settled internal transactions of the batch's business date, for the missing-record check. */
    private List<InternalTransactionView> settledInternalFor(SettlementBatchEntity batch) {
        Instant from = batch.getBusinessDate().atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = batch.getBusinessDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        return internalTransactions
                .findByStatusAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(
                        InternalTransactionEntity.SETTLED_STATUS, from, to)
                .stream()
                .map(InternalTransactionView::of)
                .toList();
    }
}
