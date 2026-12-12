package com.finflow.reconciliation.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Verified aggregate facts for operator questions. Every number is computed from the exception table; no value
 * comes from a language model.
 *
 * @param openBySeverity            open exceptions per severity
 * @param openByCategory            open exceptions per finding category
 * @param openedThisWindowByCategory exceptions opened in the current window, per category
 * @param openedPreviousWindowByCategory exceptions opened in the preceding window, per category
 * @param categoryChange            current minus previous, per category (negative means fewer)
 * @param oldestOpenAt              creation time of the oldest open exception, null when none are open
 */
public record ExceptionInsightsResponse(
        Instant generatedAt,
        int windowDays,
        Instant from,
        Instant to,
        long openTotal,
        Map<String, Long> openBySeverity,
        Map<String, Long> openByCategory,
        Map<String, Long> openedThisWindowByCategory,
        Map<String, Long> openedPreviousWindowByCategory,
        Map<String, Long> categoryChange,
        Instant oldestOpenAt
) {
}
