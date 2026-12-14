package com.finflow.reconciliation.outbox;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class OutboxRetentionJobTest {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");

    @Test
    void deletesOnlyPublishedRowsOlderThanTheRetentionPeriod() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxRetentionJob job = new OutboxRetentionJob(
                repository, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(7));
        when(repository.deleteByStatusAndPublishedAtBefore(
                OutboxStatus.PUBLISHED, NOW.minus(Duration.ofDays(7)))).thenReturn(5L);

        job.removeExpiredRows();

        verify(repository).deleteByStatusAndPublishedAtBefore(OutboxStatus.PUBLISHED, NOW.minus(Duration.ofDays(7)));
        verifyNoMoreInteractions(repository);
    }
}
