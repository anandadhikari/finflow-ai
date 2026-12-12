package com.finflow.reconciliation.service;

import com.finflow.reconciliation.dto.ExceptionInsightsResponse;
import com.finflow.reconciliation.entity.ExceptionSeverity;
import com.finflow.reconciliation.entity.ExceptionStatus;
import com.finflow.reconciliation.repository.ReconciliationExceptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Computes verified exception aggregates for the AI assistant's portfolio questions. */
@Service
public class ExceptionInsightsService {

    private final ReconciliationExceptionRepository exceptions;
    private final Clock clock;

    public ExceptionInsightsService(ReconciliationExceptionRepository exceptions, Clock clock) {
        this.exceptions = exceptions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ExceptionInsightsResponse insights(int days) {
        int windowDays = Math.max(1, Math.min(days, 90));
        Instant to = Instant.now(clock);
        Instant from = to.minus(Duration.ofDays(windowDays));
        Instant previousFrom = from.minus(Duration.ofDays(windowDays));

        Map<String, Long> openBySeverity = zeroesForSeverities();
        for (Object[] row : exceptions.countByStatusAndSeverity(ExceptionStatus.OPEN)) {
            openBySeverity.put(((ExceptionSeverity) row[0]).name(), ((Number) row[1]).longValue());
        }

        Map<String, Long> openByCategory = map(exceptions.countByStatusAndCategory(ExceptionStatus.OPEN));
        Map<String, Long> current = map(exceptions.countCreatedBetweenByCategory(from, to));
        Map<String, Long> previous = map(exceptions.countCreatedBetweenByCategory(previousFrom, from));
        Map<String, Long> change = new LinkedHashMap<>();
        for (String category : union(previous, current)) {
            change.put(category, current.getOrDefault(category, 0L)
                    - previous.getOrDefault(category, 0L));
        }

        long openTotal = openBySeverity.values().stream().mapToLong(Long::longValue).sum();
        return new ExceptionInsightsResponse(
                to,
                windowDays,
                from,
                to,
                openTotal,
                openBySeverity,
                openByCategory,
                current,
                previous,
                change,
                exceptions.oldestCreatedAt(ExceptionStatus.OPEN));
    }

    private static Map<String, Long> zeroesForSeverities() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (ExceptionSeverity severity : ExceptionSeverity.values()) {
            counts.put(severity.name(), 0L);
        }
        return counts;
    }

    private static Map<String, Long> map(java.util.List<Object[]> rows) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Object[] row : rows) {
            counts.put((String) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    private static java.util.Set<String> union(Map<String, Long> left, Map<String, Long> right) {
        java.util.Set<String> categories = new java.util.LinkedHashSet<>(left.keySet());
        categories.addAll(right.keySet());
        return categories;
    }
}
