package com.finflow.transaction.service;

import com.finflow.transaction.entity.TransactionStatus;
import com.finflow.transaction.repository.TransactionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionHealthMonitorTest {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");

    private final TransactionRepository repository = mock(TransactionRepository.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @Test
    void countsTransactionsThatHaveBeenProcessingPastTheThreshold() {
        TransactionHealthMonitor monitor = new TransactionHealthMonitor(
                repository, Clock.fixed(NOW, ZoneOffset.UTC), registry, Duration.ofMinutes(5));
        when(repository.countByStatusAndUpdatedAtBefore(
                eq(TransactionStatus.PROCESSING), eq(NOW.minus(Duration.ofMinutes(5))))).thenReturn(3L);

        monitor.reportStuckTransactions();

        assertEquals(3.0, registry.counter("finflow.transaction.stuck").count());
    }

    @Test
    void doesNotIncrementTheCounterWhenNothingIsStuck() {
        TransactionHealthMonitor monitor = new TransactionHealthMonitor(
                repository, Clock.fixed(NOW, ZoneOffset.UTC), registry, Duration.ofMinutes(5));
        when(repository.countByStatusAndUpdatedAtBefore(
                eq(TransactionStatus.PROCESSING), eq(NOW.minus(Duration.ofMinutes(5))))).thenReturn(0L);

        monitor.reportStuckTransactions();

        assertEquals(0.0, registry.counter("finflow.transaction.stuck").count());
        verify(repository).countByStatusAndUpdatedAtBefore(
                TransactionStatus.PROCESSING, NOW.minus(Duration.ofMinutes(5)));
    }
}
