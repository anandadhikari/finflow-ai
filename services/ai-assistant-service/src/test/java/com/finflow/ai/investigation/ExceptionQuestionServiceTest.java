package com.finflow.ai.investigation;

import com.finflow.ai.dto.QuestionResponse;
import com.finflow.ai.facts.ExceptionInsights;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ExceptionQuestionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    private final ExceptionQuestionService service =
            new ExceptionQuestionService(days -> insights());

    @Test
    void summarisesHighPriorityOpenWorkFromVerifiedFacts() {
        QuestionResponse response = service.answer("Summarize all high-priority unresolved exceptions", 7);

        assertTrue(response.answer().contains("3 open exceptions"));
        assertTrue(response.answer().contains("1 HIGH"));
        assertTrue(response.answer().contains("AMOUNT_MISMATCH=2"));
        assertTrue(response.generatedBy().contains("deterministic-reconciliation-facts"));
    }

    @Test
    void namesTheCategoryWithTheLargestIncrease() {
        QuestionResponse response = service.answer("Which payment failure category increased this week?", 7);

        assertTrue(response.answer().contains("AMOUNT_MISMATCH"));
        assertTrue(response.answer().contains("+2"));
        assertTrue(response.answer().contains("3 opened this window"));
    }

    @Test
    void reportsNoIncreaseWhenEveryChangeIsNonPositive() {
        ExceptionQuestionService flat = new ExceptionQuestionService(days -> new ExceptionInsights(
                NOW, 7, NOW.minusSeconds(604800), NOW, 0, Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of("AMOUNT_MISMATCH", 0L), null));

        QuestionResponse response = flat.answer("Which category increased this week?", 7);

        assertTrue(response.answer().contains("No exception category increased"));
    }

    private static ExceptionInsights insights() {
        Map<String, Long> severity = new LinkedHashMap<>();
        severity.put("LOW", 1L);
        severity.put("MEDIUM", 1L);
        severity.put("HIGH", 1L);
        Map<String, Long> openByCategory = new LinkedHashMap<>();
        openByCategory.put("AMOUNT_MISMATCH", 2L);
        openByCategory.put("MISSING_INTERNAL", 1L);
        Map<String, Long> current = new LinkedHashMap<>();
        current.put("AMOUNT_MISMATCH", 3L);
        Map<String, Long> previous = new LinkedHashMap<>();
        previous.put("AMOUNT_MISMATCH", 1L);
        Map<String, Long> change = new LinkedHashMap<>();
        change.put("AMOUNT_MISMATCH", 2L);
        return new ExceptionInsights(NOW, 7, NOW.minusSeconds(604800), NOW, 3, severity,
                openByCategory, current, previous, change, NOW.minusSeconds(86400));
    }
}
