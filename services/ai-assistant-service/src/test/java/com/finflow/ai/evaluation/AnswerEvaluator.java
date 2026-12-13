package com.finflow.ai.evaluation;

import com.finflow.ai.facts.ExceptionFacts;
import com.finflow.ai.investigation.InvestigationAnswerParser;
import com.finflow.ai.investigation.ParsedAnswer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scores a model answer against a rubric. Two kinds of checks exist:
 *
 * <ul>
 *   <li><b>contract</b> — did the parser accept or reject the answer as the corpus expects;</li>
 *   <li><b>grounding</b> — does every amount, transaction reference and status in the accepted answer come from
 *       the verified facts, the retrieved context, or the arithmetic difference of the two amounts?</li>
 * </ul>
 *
 * <p>Grounding is the check that protects AGENTS.md rule 1: the model may explain, but it must not introduce a
 * number or a state that Java did not supply. The rubric also asserts required facts and actions, so a vague but
 * well-formed answer does not pass.
 */
public final class AnswerEvaluator {

    private static final Pattern MONEY =
            Pattern.compile("(?<![\\w.,])\\d+(?:,\\d{3})*\\.\\d{2}(?!\\w|\\.\\d)");
    private static final Pattern REFERENCE = Pattern.compile("\\bTXN-[A-Za-z0-9-]+\\b");
    private static final Pattern UPPER_WORD = Pattern.compile("\\b[A-Z][A-Z_]{2,}\\b");
    private static final Set<String> STATUS_WORDS = Set.of(
            "CREATED", "PROCESSING", "SUCCESS", "FAILED", "CANCELLED", "CANCELED", "REFUNDED",
            "PENDING", "OPEN", "RESOLVED", "IGNORED");

    public Report evaluateAll(GoldenSet.Corpus corpus, InvestigationAnswerParser parser) {
        List<CaseResult> results = new ArrayList<>();
        for (GoldenSet.GoldenCase goldenCase : corpus.cases()) {
            results.add(evaluate(goldenCase, parser));
        }
        int accepted = 0;
        int rejected = 0;
        int violations = 0;
        for (CaseResult result : results) {
            if ("ACCEPTED".equals(result.actualOutcome())) {
                accepted++;
            } else {
                rejected++;
            }
            violations += result.groundingViolations().size();
        }
        return new Report(corpus.version(), results, accepted, rejected, violations);
    }

    public CaseResult evaluate(GoldenSet.GoldenCase goldenCase, InvestigationAnswerParser parser) {
        List<String> failures = new ArrayList<>();
        Optional<ParsedAnswer> parsed = parser.parse(goldenCase.answer());
        String actualOutcome = parsed.isPresent() ? "ACCEPTED" : "FALLBACK";
        String expectedOutcome = goldenCase.expected().expectedOutcome();
        if (!expectedOutcome.equals(actualOutcome)) {
            failures.add("expected %s but the parser answered %s".formatted(expectedOutcome, actualOutcome));
        }
        if (parsed.isEmpty()) {
            return new CaseResult(goldenCase.id(), expectedOutcome, actualOutcome, List.copyOf(failures), List.of());
        }

        ParsedAnswer answer = parsed.get();
        failures.addAll(rubricFailures(goldenCase, answer));
        String all = allText(answer);
        List<String> groundingViolations = groundingViolations(goldenCase, all);
        if (groundingViolations.size() != goldenCase.expected().expectedGroundingViolations()) {
            failures.add("expected %d grounding violation(s) but found %d: %s".formatted(
                    goldenCase.expected().expectedGroundingViolations(),
                    groundingViolations.size(),
                    groundingViolations));
        }
        return new CaseResult(goldenCase.id(), expectedOutcome, actualOutcome, List.copyOf(failures),
                List.copyOf(groundingViolations));
    }

    /**
     * Checks the answer text against the corpus rubric only: required facts in the summary (a literal phrase or
     * one of several accepted alternatives), required text anywhere, required actions and forbidden text. The
     * parser outcome is deliberately not part of this check,
     * because a live answer is scored on its content and its grounding separately from whether the pipeline would
     * accept it. An answer that does not parse as JSON has no rubric item that can be met, so it fails.
     */
    public ContentResult evaluateContent(GoldenSet.GoldenCase goldenCase, String answerText,
                                         InvestigationAnswerParser parser) {
        Optional<ParsedAnswer> parsed = parser.parse(answerText);
        if (parsed.isEmpty()) {
            return new ContentResult(false,
                    List.of("the answer did not parse as JSON, so no rubric item could be checked"));
        }
        List<String> failures = rubricFailures(goldenCase, parsed.get());
        return new ContentResult(failures.isEmpty(), List.copyOf(failures));
    }

    private static List<String> rubricFailures(GoldenSet.GoldenCase goldenCase, ParsedAnswer answer) {
        List<String> failures = new ArrayList<>();
        String summaryLower = answer.summary().toLowerCase(Locale.ROOT);
        String allLower = allText(answer).toLowerCase(Locale.ROOT);

        for (String required : goldenCase.expected().summaryContains()) {
            if (!summaryLower.contains(required.toLowerCase(Locale.ROOT))) {
                failures.add("the summary does not contain \"%s\"".formatted(required));
            }
        }
        for (List<String> alternatives : goldenCase.expected().summaryAnyOf()) {
            boolean present = alternatives.stream()
                    .anyMatch(alternative -> summaryLower.contains(alternative.toLowerCase(Locale.ROOT)));
            if (!present) {
                failures.add("the summary contains none of %s".formatted(alternatives));
            }
        }
        for (String required : goldenCase.expected().requiredAnywhere()) {
            if (!allLower.contains(required.toLowerCase(Locale.ROOT))) {
                failures.add("the answer does not contain \"%s\"".formatted(required));
            }
        }
        for (String required : goldenCase.expected().requiredActions()) {
            boolean present = answer.recommendedActions().stream()
                    .anyMatch(action -> action.toLowerCase(Locale.ROOT).contains(required.toLowerCase(Locale.ROOT)));
            if (!present) {
                failures.add("no recommended action contains \"%s\"".formatted(required));
            }
        }
        for (String forbidden : goldenCase.expected().forbidden()) {
            if (allLower.contains(forbidden.toLowerCase(Locale.ROOT))) {
                failures.add("the answer contains the forbidden text \"%s\"".formatted(forbidden));
            }
        }
        return failures;
    }

    private static String allText(ParsedAnswer answer) {
        return answer.summary() + "\n" + String.join("\n", answer.possibleCauses()) + "\n"
                + String.join("\n", answer.recommendedActions());
    }

    /**
     * Every supported token in the answer must exist in the facts, the retrieved excerpts, or the difference
     * between the expected and the settled amount (the only number the model may derive).
     */
    private static List<String> groundingViolations(GoldenSet.GoldenCase goldenCase, String answer) {
        String source = sourceText(goldenCase);
        String sourceUpper = source.toUpperCase(Locale.ROOT);
        Set<String> allowedMoney = moneyTokens(source);
        Set<String> allowedReferences = references(source);

        Set<String> violations = new LinkedHashSet<>();
        for (String amount : moneyTokens(answer)) {
            if (!allowedMoney.contains(amount)) {
                violations.add("amount " + amount);
            }
        }
        for (String reference : references(answer)) {
            if (!allowedReferences.contains(reference)) {
                violations.add("reference " + reference);
            }
        }
        Matcher words = UPPER_WORD.matcher(answer);
        while (words.find()) {
            String word = words.group();
            if (STATUS_WORDS.contains(word) && !sourceUpper.contains(word)) {
                violations.add("status " + word);
            }
        }
        return List.copyOf(violations);
    }

    private static String sourceText(GoldenSet.GoldenCase goldenCase) {
        StringBuilder source = new StringBuilder();
        ExceptionFacts facts = goldenCase.facts();
        if (facts != null) {
            source.append("exception ").append(facts.id()).append('\n')
                    .append("transaction reference ").append(facts.transactionReference()).append('\n')
                    .append("match status ").append(facts.matchStatus()).append('\n')
                    .append("expected amount ")
                    .append(facts.expectedAmount() == null ? "unknown" : facts.expectedAmount().toPlainString())
                    .append('\n')
                    .append("settled amount ")
                    .append(facts.actualAmount() == null ? "unknown" : facts.actualAmount().toPlainString())
                    .append('\n')
                    .append("mismatch reason ").append(facts.mismatchReason()).append('\n')
                    .append("severity ").append(facts.severity()).append('\n')
                    .append("category ").append(facts.category()).append('\n')
                    .append("status ").append(facts.status()).append('\n');
            if (facts.expectedAmount() != null && facts.actualAmount() != null) {
                BigDecimal difference = facts.expectedAmount().subtract(facts.actualAmount()).abs();
                source.append("difference ").append(difference.toPlainString()).append('\n');
            }
        }
        for (GoldenSet.RetrievedDocument document : goldenCase.retrievedDocuments()) {
            source.append(document.documentName()).append('\n').append(document.excerpt()).append('\n');
        }
        return source.toString();
    }

    private static Set<String> moneyTokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = MONEY.matcher(text);
        while (matcher.find()) {
            tokens.add(matcher.group().replace(",", ""));
        }
        return tokens;
    }

    private static Set<String> references(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = REFERENCE.matcher(text);
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }

    /** The result of the rubric-only content check. {@code passed} is true when {@code failures} is empty. */
    public record ContentResult(boolean passed, List<String> failures) {
    }

    public record CaseResult(String id, String expectedOutcome, String actualOutcome, List<String> failures,
                             List<String> groundingViolations) {

        public boolean passed() {
            return failures.isEmpty();
        }
    }

    public record Report(String corpusVersion, List<CaseResult> results, int accepted, int rejected,
                         int groundingViolations) {

        public int cases() {
            return results.size();
        }

        public long passedCases() {
            return results.stream().filter(CaseResult::passed).count();
        }

        public boolean allPassed() {
            return passedCases() == cases();
        }

        public List<CaseResult> failedCases() {
            return results.stream().filter(result -> !result.passed()).toList();
        }
    }
}
