package com.finflow.reconciliation.service;

import com.finflow.reconciliation.dto.ExceptionInsightsResponse;
import com.finflow.reconciliation.entity.ExceptionSeverity;
import com.finflow.reconciliation.entity.ExceptionStatus;
import com.finflow.reconciliation.repository.ReconciliationExceptionRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The aggregate arithmetic and the window boundaries, without a database. The integration test covers the same
 * query path over PostgreSQL; this test pins the numbers the AI assistant must be able to trust.
 */
class ExceptionInsightsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-12T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void computesTotalsWindowsAndChange() {
        ReconciliationExceptionRepository repository = mock(ReconciliationExceptionRepository.class);
        when(repository.countByStatusAndSeverity(ExceptionStatus.OPEN)).thenReturn(List.<Object[]>of(
                new Object[]{ExceptionSeverity.HIGH, 3L},
                new Object[]{ExceptionSeverity.MEDIUM, 1L}));
        when(repository.countByStatusAndCategory(ExceptionStatus.OPEN)).thenReturn(List.<Object[]>of(
                new Object[]{"AMOUNT_MISMATCH", 2L},
                new Object[]{"MISSING_INTERNAL", 2L}));
        when(repository.countCreatedBetweenByCategory(NOW.minus(Duration.ofDays(7)), NOW))
                .thenReturn(List.<Object[]>of(
                        new Object[]{"AMOUNT_MISMATCH", 5L},
                        new Object[]{"DUPLICATE_SETTLEMENT", 1L}));
        when(repository.countCreatedBetweenByCategory(NOW.minus(Duration.ofDays(14)), NOW.minus(Duration.ofDays(7))))
                .thenReturn(List.<Object[]>of(new Object[]{"AMOUNT_MISMATCH", 2L}));
        Instant oldest = Instant.parse("2026-12-01T09:30:00Z");
        when(repository.oldestCreatedAt(ExceptionStatus.OPEN)).thenReturn(oldest);

        ExceptionInsightsResponse response = new ExceptionInsightsService(repository, CLOCK).insights(7);

        assertEquals(7, response.windowDays());
        assertEquals(NOW, response.to());
        assertEquals(NOW.minus(Duration.ofDays(7)), response.from());
        assertEquals(4L, response.openTotal());
        assertEquals(Map.of("LOW", 0L, "MEDIUM", 1L, "HIGH", 3L), response.openBySeverity());
        assertEquals(Map.of("AMOUNT_MISMATCH", 2L, "MISSING_INTERNAL", 2L), response.openByCategory());
        assertEquals(Map.of("AMOUNT_MISMATCH", 5L, "DUPLICATE_SETTLEMENT", 1L),
                response.openedThisWindowByCategory());
        assertEquals(Map.of("AMOUNT_MISMATCH", 2L), response.openedPreviousWindowByCategory());
        assertEquals(Map.of("AMOUNT_MISMATCH", 3L, "DUPLICATE_SETTLEMENT", 1L), response.categoryChange(),
                "a category that only exists in one window must still appear in the change");
        assertEquals(oldest, response.oldestOpenAt());
    }

    @Test
    void clampsTheWindowToTheSupportedRange() {
        ReconciliationExceptionRepository repository = emptyRepository();
        ExceptionInsightsService service = new ExceptionInsightsService(repository, CLOCK);

        assertEquals(1, service.insights(0).windowDays());
        assertEquals(90, service.insights(5_000).windowDays());
        verify(repository).countCreatedBetweenByCategory(NOW.minus(Duration.ofDays(1)), NOW);
        verify(repository).countCreatedBetweenByCategory(NOW.minus(Duration.ofDays(180)),
                NOW.minus(Duration.ofDays(90)));
    }

    @Test
    void reportsEverySeverityAndNoOldestExceptionWhenTheQueueIsEmpty() {
        ExceptionInsightsResponse response = new ExceptionInsightsService(emptyRepository(), CLOCK).insights(7);

        assertEquals(0L, response.openTotal());
        assertEquals(Map.of("LOW", 0L, "MEDIUM", 0L, "HIGH", 0L), response.openBySeverity());
        assertEquals(Map.of(), response.categoryChange());
        assertNull(response.oldestOpenAt());
    }

    private static ReconciliationExceptionRepository emptyRepository() {
        ReconciliationExceptionRepository repository = mock(ReconciliationExceptionRepository.class);
        when(repository.countByStatusAndSeverity(ExceptionStatus.OPEN)).thenReturn(List.of());
        when(repository.countByStatusAndCategory(ExceptionStatus.OPEN)).thenReturn(List.of());
        when(repository.countCreatedBetweenByCategory(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of());
        when(repository.oldestCreatedAt(ExceptionStatus.OPEN)).thenReturn(null);
        return repository;
    }
}
