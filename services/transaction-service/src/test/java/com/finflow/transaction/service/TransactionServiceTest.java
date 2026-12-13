package com.finflow.transaction.service;

import com.finflow.transaction.dto.CreationResult;
import com.finflow.transaction.dto.CreateTransactionRequest;
import com.finflow.transaction.dto.PageResponse;
import com.finflow.transaction.dto.TransactionResponse;
import com.finflow.transaction.entity.TransactionEntity;
import com.finflow.transaction.entity.TransactionStatus;
import com.finflow.transaction.event.TransactionEventPublisher;
import com.finflow.transaction.exception.InvalidTransactionStateException;
import com.finflow.transaction.exception.TransactionNotFoundException;
import com.finflow.transaction.mapper.TransactionMapper;
import com.finflow.transaction.outbox.OutboxEventRepository;
import com.finflow.transaction.repository.IdempotencyKeyRepository;
import com.finflow.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:15:30Z");
    private static final UUID CUSTOMER_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID TRANSACTION_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final String IDEMPOTENCY_KEY = "key-1";

    @Mock
    private TransactionRepository repository;

    @Mock
    private TransactionWriter writer;

    @Mock
    private TransactionEventPublisher eventPublisher;

    @Mock
    private OutboxEventRepository outboxRepository;

    @Mock
    private IdempotencyKeyRepository idempotencyKeyRepository;

    @Mock
    private TraceProvider traceProvider;

    private TransactionService service;

    @BeforeEach
    void setUp() {
        service = new TransactionService(repository, idempotencyKeyRepository, writer, new TransactionMapper(), eventPublisher,
                traceProvider, outboxRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createsNewTransactionWhenTheKeyIsUnused() {
        CreateTransactionRequest request = sampleRequest();
        TransactionEntity entity = sampleEntity();
        when(idempotencyKeyRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty());
        when(writer.create(request, IDEMPOTENCY_KEY, NOW)).thenReturn(entity);

        CreationResult result = service.create(request, "  key-1  ");

        assertTrue(result.created());
        assertEquals(TRANSACTION_ID, result.transaction().id());
        assertEquals(TransactionStatus.CREATED, result.transaction().status());
        assertEquals(new BigDecimal("2500.00"), result.transaction().amount());
    }

    @Test
    void returnsTheStoredTransactionForAReplayedKeyWithoutWriting() {
        CreateTransactionRequest request = sampleRequest();
        when(idempotencyKeyRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.of(new com.finflow.transaction.entity.IdempotencyKeyEntity(
                        java.util.UUID.randomUUID(), CUSTOMER_ID, IDEMPOTENCY_KEY, TRANSACTION_ID, NOW, NOW.plusSeconds(3600))));
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.of(sampleEntity()));

        CreationResult result = service.create(request, IDEMPOTENCY_KEY);

        assertFalse(result.created());
        assertEquals(TRANSACTION_ID, result.transaction().id());
        verifyNoInteractions(writer, eventPublisher);
    }

    @Test
    void returnsTheWinnerWhenAConcurrentInsertLosesTheUniqueConstraint() {
        CreateTransactionRequest request = sampleRequest();
        when(idempotencyKeyRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty(),
                        Optional.of(new com.finflow.transaction.entity.IdempotencyKeyEntity(
                                java.util.UUID.randomUUID(), CUSTOMER_ID, IDEMPOTENCY_KEY, TRANSACTION_ID, NOW, NOW.plusSeconds(3600))));
        when(writer.create(request, IDEMPOTENCY_KEY, NOW))
                .thenThrow(new DataIntegrityViolationException("duplicate idempotency key"));
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.of(sampleEntity()));

        CreationResult result = service.create(request, IDEMPOTENCY_KEY);

        assertFalse(result.created());
        assertEquals(TRANSACTION_ID, result.transaction().id());
    }

    @Test
    void surfacesTheConflictWhenNoRowMatchesTheKey() {
        CreateTransactionRequest request = sampleRequest();
        when(idempotencyKeyRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty());
        when(writer.create(request, IDEMPOTENCY_KEY, NOW))
                .thenThrow(new DataIntegrityViolationException("duplicate transaction reference"));
        when(idempotencyKeyRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty());

        assertThrows(DataIntegrityViolationException.class, () -> service.create(request, IDEMPOTENCY_KEY));
    }

    @Test
    void cancelMovesACreatedTransactionToCancelledAndPublishesTheEvent() {
        TransactionEntity entity = sampleEntity();
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.of(entity));
        when(repository.saveAndFlush(entity)).thenReturn(entity);

        TransactionResponse response = service.cancel(TRANSACTION_ID);

        assertEquals(TransactionStatus.CANCELLED, response.status());
        assertEquals(NOW, response.updatedAt());
        verify(eventPublisher).transactionCancelled(eq(entity), eq(NOW), any());
    }

    @Test
    void cancelMovesAProcessingTransactionToCancelledWithoutRequestingAnEarlyRefund() {
        TransactionEntity entity = sampleEntity();
        entity.transitionTo(TransactionStatus.PROCESSING, NOW);
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.of(entity));
        when(repository.saveAndFlush(entity)).thenReturn(entity);

        TransactionResponse response = service.cancel(TRANSACTION_ID);

        assertEquals(TransactionStatus.CANCELLED, response.status());
        verify(eventPublisher).transactionCancelled(eq(entity), eq(NOW), any());
        verify(eventPublisher, never()).refundRequested(any(), any(), any());
    }

    @Test
    void refundMovesASettledTransactionToCancelledAndRequestsCompensation() {
        TransactionEntity entity = sampleEntity();
        entity.transitionTo(TransactionStatus.SUCCESS, NOW);
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.of(entity));
        when(repository.saveAndFlush(entity)).thenReturn(entity);

        TransactionResponse response = service.refund(TRANSACTION_ID);

        assertEquals(TransactionStatus.CANCELLED, response.status());
        verify(eventPublisher).transactionCancelled(eq(entity), eq(NOW), any());
        verify(eventPublisher).refundRequested(eq(entity), eq(NOW), any());
    }

    @Test
    void refundRejectsATransactionThatDidNotSettle() {
        TransactionEntity entity = sampleEntity();
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.of(entity));

        assertThrows(InvalidTransactionStateException.class, () -> service.refund(TRANSACTION_ID));
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void cancelRejectsATransactionThatIsNoLongerCreated() {
        TransactionEntity entity = sampleEntity();
        entity.cancel(NOW);
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.of(entity));

        assertThrows(InvalidTransactionStateException.class, () -> service.cancel(TRANSACTION_ID));
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void getThrowsWhenTheTransactionDoesNotExist() {
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.empty());

        assertThrows(TransactionNotFoundException.class, () -> service.get(TRANSACTION_ID));
        assertThrows(TransactionNotFoundException.class, () -> service.cancel(TRANSACTION_ID));
        assertThrows(TransactionNotFoundException.class, () -> service.history(TRANSACTION_ID));
    }

    @Test
    void searchMapsThePageAndKeepsTheRequestedPageSize() {
        PageRequest requested = PageRequest.of(0, 20);
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(sampleEntity()), requested, 1));

        PageResponse<TransactionResponse> response = service.search(
                new TransactionSearchCriteria(TransactionStatus.CREATED, CUSTOMER_ID, null, null), 0, 20);

        assertEquals(1, response.items().size());
        assertEquals(0, response.page());
        assertEquals(20, response.size());
        assertEquals(1, response.totalElements());
        assertEquals(1, response.totalPages());
    }

    @Test
    void historyReturnsTheOutboxRowsOfTheAggregate() {
        when(repository.findById(TRANSACTION_ID)).thenReturn(Optional.of(sampleEntity()));
        when(outboxRepository.findByAggregateIdOrderByCreatedAtAsc(TRANSACTION_ID)).thenReturn(List.of());

        assertTrue(service.history(TRANSACTION_ID).isEmpty());
    }

    private static CreateTransactionRequest sampleRequest() {
        return new CreateTransactionRequest(CUSTOMER_ID, new BigDecimal("2500.00"), "INR", "UPI");
    }

    private static TransactionEntity sampleEntity() {
        return new TransactionEntity(TRANSACTION_ID, "TXN-0000000000000001", CUSTOMER_ID,
                new BigDecimal("2500.00"), "INR", "UPI", IDEMPOTENCY_KEY, NOW);
    }
}
