package com.finflow.transaction.service;

import com.finflow.common.events.DomainEventMapper;
import com.finflow.common.events.TraceContext;
import com.finflow.transaction.dto.OutboxRequeueResponse;
import com.finflow.transaction.entity.OutboxRequeueAudit;
import com.finflow.transaction.outbox.OutboxEventEntity;
import com.finflow.transaction.outbox.OutboxEventRepository;
import com.finflow.transaction.outbox.OutboxStatus;
import com.finflow.transaction.repository.OutboxRequeueAuditRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxRequeueServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    @Mock
    private OutboxEventRepository outbox;

    @Mock
    private OutboxRequeueAuditRepository audits;

    private OutboxRequeueService service() {
        return new OutboxRequeueService(outbox, audits, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void requeuesOnlyATerminalRowAndAuditsIt() {
        OutboxEventEntity row = failedRow();
        UUID eventId = row.getId();
        when(outbox.findById(eventId)).thenReturn(Optional.of(row));

        OutboxRequeueResponse response = service().requeue(List.of(eventId), "admin.alice");

        assertEquals(new OutboxRequeueResponse(1, 1, 0, 0), response);
        assertEquals(OutboxStatus.PENDING, row.getStatus());
        assertEquals(0, row.getAttempts());

        ArgumentCaptor<OutboxRequeueAudit> audit = ArgumentCaptor.forClass(OutboxRequeueAudit.class);
        verify(audits).save(audit.capture());
        assertEquals("REQUEUED", audit.getValue().getStatus());
        assertEquals("admin.alice", audit.getValue().getRequeuedBy());
    }

    @Test
    void skipsRowsThatAreNotFailedAndRowsThatDoNotExist() {
        OutboxEventEntity pending = new OutboxEventEntity(
                UUID.randomUUID(), "transaction-events", "key", UUID.randomUUID(),
                "TransactionCreated", DomainEventMapper.toPayload(Map.of("x", "y")),
                TraceContext.random(), NOW);
        UUID pendingId = pending.getId();
        UUID missingId = UUID.randomUUID();
        when(outbox.findById(pendingId)).thenReturn(Optional.of(pending));
        when(outbox.findById(missingId)).thenReturn(Optional.empty());

        OutboxRequeueResponse response = service().requeue(List.of(pendingId, missingId), "admin.alice");

        assertEquals(new OutboxRequeueResponse(2, 0, 1, 1), response);
        assertEquals(OutboxStatus.PENDING, pending.getStatus());
        verify(audits, org.mockito.Mockito.times(2)).save(any());
    }

    private static OutboxEventEntity failedRow() {
        OutboxEventEntity row = new OutboxEventEntity(
                UUID.randomUUID(), "transaction-events", "key", UUID.randomUUID(),
                "TransactionCreated", DomainEventMapper.toPayload(Map.of("x", "y")),
                TraceContext.random(), NOW);
        row.markFailed("broker down", 1);
        return row;
    }
}
