package com.finflow.ai.investigation;

import com.finflow.ai.dto.QuestionResponse;
import com.finflow.ai.facts.ExceptionInsights;
import com.finflow.ai.facts.ExceptionInsightsProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Answers portfolio questions from verified aggregates.
 *
 * <p>These questions ask for totals and trends, which the model cannot compute reliably. The deterministic
 * answerer therefore produces the numbers from the Reconciliation Service facts and leaves per-exception
 * explanations to the investigation pipeline.
 */
@Service
public class ExceptionQuestionService {

    private static final String GENERATED_BY = "deterministic-reconciliation-facts";

    private final ExceptionInsightsProvider provider;

    public ExceptionQuestionService(ExceptionInsightsProvider provider) {
        this.provider = provider;
    }

    public QuestionResponse answer(String question, Integer requestedDays) {
        int days = requestedDays == null ? 7 : Math.max(1, Math.min(requestedDays, 90));
        ExceptionInsights insights = provider.fetch(days);
        String text = question.toLowerCase(java.util.Locale.ROOT);

        String answer;
        if (text.contains("similar") || text.contains("historical")) {
            answer = historical(insights);
        } else if (text.contains("increase") || text.contains("increased")
                || (text.contains("category") && text.contains("week"))) {
            answer = increases(insights);
        } else if (text.contains("high") || text.contains("unresolved") || text.contains("summar")) {
            answer = highPriority(insights);
        } else {
            answer = summary(insights);
        }
        return new QuestionResponse(answer, GENERATED_BY, insights);
    }

    private static String highPriority(ExceptionInsights insights) {
        long high = insights.openBySeverity().getOrDefault("HIGH", 0L);
        long medium = insights.openBySeverity().getOrDefault("MEDIUM", 0L);
        long low = insights.openBySeverity().getOrDefault("LOW", 0L);
        return "There are %d open exceptions: %d HIGH, %d MEDIUM and %d LOW. %s Oldest open exception: %s."
                .formatted(insights.openTotal(), high, medium, low,
                        categories(insights.openByCategory()),
                        insights.oldestOpenAt() == null ? "none" : insights.oldestOpenAt());
    }

    private static String increases(ExceptionInsights insights) {
        Map.Entry<String, Long> top = insights.categoryChange().entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .orElse(null);
        if (top == null || top.getValue() <= 0) {
            return "No exception category increased in the last %d days compared with the %d days before."
                    .formatted(insights.windowDays(), insights.windowDays());
        }
        return "The category with the largest increase over the last %d days is %s: %+d exceptions "
                .formatted(insights.windowDays(), top.getKey(), top.getValue())
                + "(%d opened this window, %d in the previous window)."
                .formatted(insights.openedThisWindowByCategory().getOrDefault(top.getKey(), 0L),
                        insights.openedPreviousWindowByCategory().getOrDefault(top.getKey(), 0L));
    }

    private static String historical(ExceptionInsights insights) {
        String all = insights.openByCategory().entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .map(entry -> "%s=%d".formatted(entry.getKey(), entry.getValue()))
                .collect(Collectors.joining(", "));
        return "Open exceptions by category: %s. Newly opened in the last %d days: %s."
                .formatted(all, insights.windowDays(), categories(insights.openedThisWindowByCategory()));
    }

    private static String summary(ExceptionInsights insights) {
        return "There are %d open exceptions. Severity: %s. Open by category: %s. Oldest open exception: %s."
                .formatted(insights.openTotal(),
                        insights.openBySeverity().entrySet().stream()
                                .sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
                                .map(entry -> entry.getKey() + "=" + entry.getValue())
                                .collect(Collectors.joining(", ")),
                        categories(insights.openByCategory()),
                        insights.oldestOpenAt() == null ? "none" : insights.oldestOpenAt());
    }

    private static String categories(Map<String, Long> counts) {
        if (counts.isEmpty()) {
            return "no categories";
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .map(entry -> "%s=%d".formatted(entry.getKey(), entry.getValue()))
                .collect(Collectors.joining(", "));
    }
}
