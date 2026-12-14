package com.finflow.ai.investigation;

import com.finflow.ai.facts.ExceptionFacts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic guard against an answer that contradicts the verified facts.
 *
 * <p>The prompt asks the model to copy the amounts, but a small model can still write a sentence such as "The
 * settled amount is not recorded" while the facts contain the amount. Java owns financial truth (AGENTS.md rule 1),
 * so the summary is checked against the facts and an answer with a contradiction is discarded. The caller then uses
 * the deterministic fallback, which states the recorded facts.
 *
      * <p>Only declarative claims in the summary are checked. Causes and actions are hypotheses or instructions, so a
 * sentence such as "check whether the settled amount is missing" is not a statement about the record. Every money
 * value in the summary must be the expected amount, the settled amount or their absolute difference.
 */
public final class AnswerFactChecker {

    private static final List<String> SETTLED_TERMS = List.of("settled amount", "settlement amount");
    private static final List<String> EXPECTED_TERMS =
            List.of("expected amount", "transaction amount", "recorded amount");
    private static final List<String> ABSENCE_TERMS =
            List.of("not recorded", "not available", "not found", "unknown", "missing", "not provided");
    /** Phrases that claim the settlement file holds the reference more than once. */
    private static final List<String> DUPLICATE_CLAIMS = List.of(
            "appears twice", "listed twice", "appears more than once", "lists this reference more than once",
            "listed more than once", "duplicate entry", "duplicate reference", "duplicate settlement",
            "two settlement lines", "two lines for this reference");
    private static final Pattern MONEY =
            Pattern.compile("(?<![\\w.,])\\d+(?:,\\d{3})*\\.\\d{2}(?!\\w|\\.\\d)");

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
            // A claim that the settlement file lists the reference more than once is a statement about the record,
            // not an explanation: only DUPLICATE_SETTLEMENT facts support it. A live run on 2026-12-14 showed a
            // prompt change making the model write this sentence for a missing-internal and a pending exception.
            if (!isDuplicateSettlement(facts) && containsAny(sentence, DUPLICATE_CLAIMS)) {
                contradictions.add("the summary says the reference appears more than once, but the match status is "
                        + facts.matchStatus());
            }
        }

        Set<String> allowed = allowedAmounts(facts);
        if (!allowed.isEmpty()) {
            for (String amount : moneyTokens(summary)) {
                if (!allowed.contains(amount)) {
                    contradictions.add("the summary states the amount " + amount
                            + ", which is not one of the recorded amounts " + allowed);
                }
            }
        }
        return new Result(contradictions.isEmpty(), List.copyOf(contradictions));
    }

    private static boolean isDuplicateSettlement(ExceptionFacts facts) {
        return facts.matchStatus() != null
                && facts.matchStatus().toUpperCase(Locale.ROOT).contains("DUPLICATE_SETTLEMENT");
    }

    /** The facts and the one number the model may derive: the absolute difference between the two amounts. */
    private static Set<String> allowedAmounts(ExceptionFacts facts) {
        Set<String> allowed = new LinkedHashSet<>();
        if (facts.expectedAmount() != null) {
            allowed.add(facts.expectedAmount().toPlainString());
        }
        if (facts.actualAmount() != null) {
            allowed.add(facts.actualAmount().toPlainString());
        }
        if (facts.expectedAmount() != null && facts.actualAmount() != null) {
            allowed.add(facts.expectedAmount().subtract(facts.actualAmount()).abs().toPlainString());
        }
        return allowed;
    }

    private static Set<String> moneyTokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = MONEY.matcher(text);
        while (matcher.find()) {
            tokens.add(normalise(matcher.group()));
        }
        return tokens;
    }

    private static String normalise(String amount) {
        return amount.replace(",", "");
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
