package com.finflow.reconciliation.service;

import com.finflow.reconciliation.dto.ExceptionResponse;
import com.finflow.reconciliation.dto.PageResponse;
import com.finflow.reconciliation.entity.ExceptionReopenAuditEntity;
import com.finflow.reconciliation.entity.ExceptionSeverity;
import com.finflow.reconciliation.entity.ExceptionStatus;
import com.finflow.reconciliation.entity.ReconciliationExceptionEntity;
import com.finflow.reconciliation.entity.ReconciliationResultEntity;
import com.finflow.reconciliation.exception.ExceptionNotFoundException;
import com.finflow.reconciliation.mapper.ReconciliationMapper;
import com.finflow.reconciliation.repository.ExceptionReopenAuditRepository;
import com.finflow.reconciliation.repository.ReconciliationExceptionRepository;
import com.finflow.reconciliation.repository.ReconciliationResultRepository;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reads the exception work queue and resolves exceptions.
 *
 * <p>Resolution is the audited action: it records who closed the exception, when, and why, and it can happen
 * once. Two operators resolving the same exception at the same time conflict instead of overwriting each
 * other (optimistic lock on {@code version}).
 */
@Service
public class ExceptionService {

    private static final Logger log = LoggerFactory.getLogger(ExceptionService.class);

    private final ReconciliationExceptionRepository exceptions;
    private final ReconciliationResultRepository results;
    private final ExceptionReopenAuditRepository reopenAudits;
    private final ReconciliationMapper mapper;
    private final Clock clock;

    public ExceptionService(ReconciliationExceptionRepository exceptions,
                            ReconciliationResultRepository results,
                            ExceptionReopenAuditRepository reopenAudits,
                            ReconciliationMapper mapper,
                            Clock clock) {
        this.exceptions = exceptions;
        this.results = results;
        this.reopenAudits = reopenAudits;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Newest first; all filters are optional and combine with AND. */
    @Transactional(readOnly = true)
    public PageResponse<ExceptionResponse> search(ExceptionStatus status,
                                                  ExceptionSeverity severity,
                                                  String category,
                                                  UUID batchId,
                                                  int page,
                                                  int size) {
        Pageable pageable = PageRequest.of(page, size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        Page<ReconciliationExceptionEntity> found = exceptions.findAll(
                filters(status, severity, category, batchId), pageable);

        Map<UUID, ReconciliationResultEntity> resultsById = results
                .findAllById(found.getContent().stream()
                        .map(ReconciliationExceptionEntity::getReconciliationResultId)
                        .toList())
                .stream()
                .collect(Collectors.toMap(ReconciliationResultEntity::getId, Function.identity()));

        return PageResponse.from(found, exception -> mapper.toResponse(
                exception,
                Objects.requireNonNull(resultsById.get(exception.getReconciliationResultId()),
                        "Exception result is missing")));
    }

    /** One exception with the finding that raised it. The AI assistant reads this through its REST client. */
    @Transactional(readOnly = true)
    public ExceptionResponse find(UUID id) {
        ReconciliationExceptionEntity exception = exceptions.findById(id)
                .orElseThrow(() -> new ExceptionNotFoundException(id));
        ReconciliationResultEntity result = results.findById(exception.getReconciliationResultId())
                .orElseThrow(() -> new IllegalStateException(
                        "Exception %s references a missing result".formatted(id)));
        return mapper.toResponse(exception, result);
    }

    @Transactional
    public ExceptionResponse assign(UUID id, String assignedTo) {
        ReconciliationExceptionEntity exception = exceptions.findById(id)
                .orElseThrow(() -> new ExceptionNotFoundException(id));

        exception.assign(assignedTo);
        exceptions.flush();

        ReconciliationResultEntity result = results.findById(exception.getReconciliationResultId())
                .orElseThrow(() -> new IllegalStateException(
                        "Exception %s references a missing result".formatted(id)));
        log.info("Reconciliation exception {} assigned to {} (category={}, batch={})",
                id, exception.getAssignedTo(), exception.getCategory(), result.getBatchId());
        return mapper.toResponse(exception, result);
    }

    @Transactional
    public ExceptionResponse ignore(UUID id, String resolutionNotes, String operator) {
        ReconciliationExceptionEntity exception = exceptions.findById(id)
                .orElseThrow(() -> new ExceptionNotFoundException(id));

        exception.ignore(resolutionNotes.trim(), operator, Instant.now(clock));
        exceptions.flush();

        ReconciliationResultEntity result = results.findById(exception.getReconciliationResultId())
                .orElseThrow(() -> new IllegalStateException(
                        "Exception %s references a missing result".formatted(id)));
        log.info("Reconciliation exception {} ignored by {} (category={}, batch={}, reference={})",
                id, operator, exception.getCategory(), result.getBatchId(), result.getTransactionReference());
        return mapper.toResponse(exception, result);
    }

    /**
     * Reopens a RESOLVED or IGNORED exception. The action is audited in the same transaction, and the optimistic
     * lock makes a reopen race a close visible as {@code 409}.
     */
    @Transactional
    public ExceptionResponse reopen(UUID id, String reason, String operator) {
        ReconciliationExceptionEntity exception = exceptions.findById(id)
                .orElseThrow(() -> new ExceptionNotFoundException(id));

        Instant now = Instant.now(clock);
        ExceptionStatus previous = exception.reopen();
        exceptions.flush();

        reopenAudits.save(new ExceptionReopenAuditEntity(
                UUID.randomUUID(), id, previous, reason.trim(), operator, now));

        ReconciliationResultEntity result = results.findById(exception.getReconciliationResultId())
                .orElseThrow(() -> new IllegalStateException(
                        "Exception %s references a missing result".formatted(id)));
        log.info("Reconciliation exception {} reopened by {} from {} (category={}, batch={}, reference={})",
                id, operator, previous, exception.getCategory(), result.getBatchId(),
                result.getTransactionReference());
        return mapper.toResponse(exception, result);
    }

    @Transactional
    public ExceptionResponse resolve(UUID id, String resolutionNotes, String operator) {
        ReconciliationExceptionEntity exception = exceptions.findById(id)
                .orElseThrow(() -> new ExceptionNotFoundException(id));

        exception.resolve(resolutionNotes.trim(), operator, Instant.now(clock));
        // Flush here so a concurrent resolution surfaces as 409 at this call, not after the response is built.
        exceptions.flush();

        ReconciliationResultEntity result = results.findById(exception.getReconciliationResultId())
                .orElseThrow(() -> new IllegalStateException(
                        "Exception %s references a missing result".formatted(id)));
        log.info("Reconciliation exception {} resolved by {} (category={}, batch={}, reference={})",
                id, operator, exception.getCategory(), result.getBatchId(), result.getTransactionReference());
        return mapper.toResponse(exception, result);
    }

    private static Specification<ReconciliationExceptionEntity> filters(ExceptionStatus status,
                                                                        ExceptionSeverity severity,
                                                                        String category,
                                                                        UUID batchId) {
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(builder.equal(root.get("status"), status));
            }
            if (severity != null) {
                predicates.add(builder.equal(root.get("severity"), severity));
            }
            if (category != null && !category.isBlank()) {
                predicates.add(builder.equal(root.get("category"), category));
            }
            if (batchId != null) {
                Subquery<UUID> batchResults = query.subquery(UUID.class);
                Root<ReconciliationResultEntity> result = batchResults.from(ReconciliationResultEntity.class);
                batchResults.select(result.get("id"))
                        .where(builder.equal(result.get("batchId"), batchId));
                predicates.add(root.get("reconciliationResultId").in(batchResults));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
