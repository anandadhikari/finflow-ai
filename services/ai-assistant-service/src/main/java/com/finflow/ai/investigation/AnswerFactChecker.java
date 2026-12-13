package com.finflow.ai.investigation;

import com.finflow.ai.facts.ExceptionFacts;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic guard against an answer that contradicts the verified facts.
 *
 * <p>The prompt asks the model to copy the amounts, but a small model can still write a sentence such as "The
 * settled amount is not recorded" while the facts contain the amount. Java owns financial truth (AGENTS.md rule 1),
 * so the summary is checked against the facts and an answer with a contradiction is discarded. The caller then uses
 * the deterministic fallback, which states the recorded facts.
 *
 * <p>Only declarative claims in the summary are checked. Causes and actions are hypotheses or instructions, so a
 * sentence such as "check whether the settled amount is missing" is not a statement about the record.
 */
public final class AnswerFactChecker {

    private static final List<String> SETTLED_TERMS = List.of("settled amount", "settlement amount");
    private static final List<String> EXPECTED_TERMS =
            List.of("expected amount", "transaction amount", "recorded amount");
    private static final List<String> ABSENCE_TERMS =
            List.of("not recorded", "not available", "not found", "unknown", "missing", "not provided");

    private AnswerFactChecker() {
    }

    /** One contradiction per claim and amount; empty when the summary agrees with the facts. */
    public record Result(boolean consistent, List<String> contradictions) {
    }

    public static Result check(ExceptionFacts facts, ParsedAnswer answer) {
        List<String> contradictions = new ArrayList<>();
        String summary = answer.summary() == null ? "" : answer.summary().toLowerCase(Locale.ROOT);
        for (String sentence : summary.split("(?<=[.!?])\\s+")) {
            if (facts.actualAmount() != null && containsAny(sentence, SETTLED_TERMS)
                    && containsAny(sentence, ABSENCE_TERMS)) {
                contradictions.add("the summary says the settled amount is absent, but the facts record "
                        + facts.actualAmount().toPlainString());
            }
            if (facts.expectedAmount() != null && containsAny(sentence, EXPECTED_TERMS)
                    && containsAny(sentence, ABSENCE_TERMS)) {
                contradictions.add("the summary says the expected amount is absent, but the facts record "
                        + facts.expectedAmount().toPlainString());
            }
        }
        return new Result(contradictions.isEmpty(), List.copyOf(contradictions));
    }

    private static boolean containsAny(String sentence, List<String> terms) {
        for (String term : terms) {
            if (sentence.contains(term)) {
                return true;
            }
        }
        return false;
    }
}
