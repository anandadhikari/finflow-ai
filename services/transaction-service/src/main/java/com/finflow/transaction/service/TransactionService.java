package com.finflow.transaction.service;

import com.finflow.common.events.TraceContext;
import com.finflow.transaction.dto.CreationResult;
import com.finflow.transaction.dto.CreateTransactionRequest;
import com.finflow.transaction.dto.PageResponse;
import com.finflow.transaction.dto.TransactionEventResponse;
import com.finflow.transaction.dto.TransactionResponse;
import com.finflow.transaction.entity.IdempotencyKeyEntity;
import com.finflow.transaction.entity.TransactionEntity;
import com.finflow.transaction.event.TransactionEventPublisher;
import com.finflow.transaction.exception.TransactionNotFoundException;
import com.finflow.transaction.mapper.TransactionMapper;
import com.finflow.transaction.outbox.OutboxEventRepository;
import com.finflow.transaction.repository.IdempotencyKeyRepository;
import com.finflow.transaction.repository.TransactionRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Predicate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class TransactionService {

    private final TransactionRepository repository;
    private final IdempotencyKeyRepository idempotencyKeys;
    private final TransactionWriter writer;
    private final TransactionMapper mapper;
    private final TransactionEventPublisher eventPublisher;
    private final TraceProvider traceProvider;
    private final OutboxEventRepository outboxRepository;
    private final Clock clock;

    public TransactionService(TransactionRepository repository,
                              IdempotencyKeyRepository idempotencyKeys,
                              TransactionWriter writer,
                              TransactionMapper mapper,
                              TransactionEventPublisher eventPublisher,
                              TraceProvider traceProvider,
                              OutboxEventRepository outboxRepository,
                              Clock clock) {
        this.repository = repository;
        this.idempotencyKeys = idempotencyKeys;
        this.writer = writer;
        this.mapper = mapper;
        this.eventPublisher = eventPublisher;
        this.traceProvider = traceProvider;
        this.outboxRepository = outboxRepository;
        this.clock = clock;
    }

    /**
     * Creates a transaction, or returns the one already created for this customer and
     * idempotency key. A concurrent duplicate loses the unique-constraint race and is answered
     * with the winner's row, so the caller never gets two transactions for one request.
     */
    public CreationResult create(CreateTransactionRequest request, String idempotencyKey) {
        String key = Objects.requireNonNull(idempotencyKey, "idempotencyKey").trim();
        Objects.requireNonNull(request, "request");

        Instant now = Instant.now(clock);
        Optional<IdempotencyKeyEntity> existingKey = idempotencyKeys.findByCustomerIdAndIdempotencyKey(request.customerId(), key);
        if (existingKey.isPresent() && existingKey.get().getExpiresAt().isAfter(now)) {
            TransactionEntity stored = repository.findById(existingKey.get().getTransactionId()).orElse(null);
            if (stored != null) {
                return new CreationResult(mapper.toResponse(stored), false);
            }
        }

        try {
            TransactionEntity created = writer.create(request, key, now);
            return new CreationResult(mapper.toResponse(created), true);
        } catch (DataIntegrityViolationException conflict) {
            // A concurrent request won the lock; resolve to its transaction.
            return idempotencyKeys.findByCustomerIdAndIdempotencyKey(request.customerId(), key)
                    .flatMap(k -> repository.findById(k.getTransactionId()))
                    .map(stored -> new CreationResult(mapper.toResponse(stored), false))
                    .orElseThrow(() -> conflict);
        }
    }

    @Transactional(readOnly = true)
    public TransactionResponse get(UUID id) {
        return mapper.toResponse(require(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> search(TransactionSearchCriteria criteria, int page, int size) {
        Sort sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
        Page<TransactionEntity> result =
                repository.findAll(matching(criteria), PageRequest.of(page, size, sort));
        return PageResponse.from(result, mapper::toResponse);
    }

    /**
     * Cancels a transaction that has not settled. A {@code PROCESSING} transaction is cancelled now; if its
     * payment settles afterwards, the saga requests the refund. Optimistic locking on {@code version} rejects a
     * concurrent status change.
     */
    @Transactional
    public TransactionResponse cancel(UUID id) {
        TransactionEntity entity = require(id);
        Instant now = Instant.now(clock);
        entity.cancel(now);
        TransactionEntity stored = repository.saveAndFlush(entity);
        eventPublisher.transactionCancelled(stored, now, traceProvider.current());
        return mapper.toResponse(stored);
    }

    /**
     * Refunds a settled transaction: it becomes terminal {@code CANCELLED} and the Payment Service is asked to
     * compensate the charge. The response exposes {@code refundedAt} once the gateway confirms.
     */
    @Transactional
    public TransactionResponse refund(UUID id) {
        TransactionEntity entity = require(id);
        Instant now = Instant.now(clock);
        entity.refund(now);
        TransactionEntity stored = repository.saveAndFlush(entity);
        TraceContext trace = traceProvider.current();
        eventPublisher.transactionCancelled(stored, now, trace);
        eventPublisher.refundRequested(stored, now, trace);
        return mapper.toResponse(stored);
    }

    /**
     * Event history of one transaction, read from the outbox so it shows exactly what was recorded
     * for the aggregate, including events still waiting to be published.
     */
    @Transactional(readOnly = true)
    public List<TransactionEventResponse> history(UUID id) {
        require(id);
        return outboxRepository.findByAggregateIdOrderByCreatedAtAsc(id).stream()
                .map(mapper::toEventResponse)
                .toList();
    }

    private TransactionEntity require(UUID id) {
        return repository.findById(id).orElseThrow(() -> new TransactionNotFoundException(id));
    }

    private static Specification<TransactionEntity> matching(TransactionSearchCriteria criteria) {
        Objects.requireNonNull(criteria, "criteria");
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (criteria.status() != null) {
                predicates.add(builder.equal(root.get("status"), criteria.status()));
            }
            if (criteria.customerId() != null) {
                predicates.add(builder.equal(root.get("customerId"), criteria.customerId()));
            }
            if (criteria.createdFrom() != null) {
                predicates.add(builder.greaterThanOrEqualTo(root.get("createdAt"), criteria.createdFrom()));
            }
            if (criteria.createdTo() != null) {
                predicates.add(builder.lessThanOrEqualTo(root.get("createdAt"), criteria.createdTo()));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
