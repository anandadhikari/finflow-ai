package com.finflow.ai.investigation;

import com.finflow.ai.facts.ExceptionFacts;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnswerFactCheckerTest {

    @Test
    void rejectsASummaryThatSaysTheSettledAmountIsNotRecordedWhenTheFactsContainIt() {
        ExceptionFacts facts = facts(new BigDecimal("1200.00"), new BigDecimal("1200.00"));
        ParsedAnswer answer = answer(
                "TXN-1 was recorded at 1200.00 and settled at 1200.00. The settled amount is not recorded.");

        AnswerFactChecker.Result result = AnswerFactChecker.check(facts, answer);

        assertFalse(result.consistent());
        assertEquals(1, result.contradictions().size());
    }

    @Test
    void rejectsASummaryThatSaysTheExpectedAmountIsUnknownWhenTheFactsContainIt() {
        ExceptionFacts facts = facts(new BigDecimal("2500.00"), new BigDecimal("2499.00"));
        ParsedAnswer answer = answer("The transaction amount is unknown for this reference.");

        assertFalse(AnswerFactChecker.check(facts, answer).consistent());
    }

    @Test
    void acceptsASummaryThatStatesBothRecordedAmounts() {
        ExceptionFacts facts = facts(new BigDecimal("2500.00"), new BigDecimal("2499.00"));
        ParsedAnswer answer = answer("TXN-1 was recorded at 2500.00 and settled at 2499.00.");

        assertTrue(AnswerFactChecker.check(facts, answer).consistent());
    }

    @Test
    void acceptsAClaimAboutAnAmountTheFactsDoNotHave() {
        ExceptionFacts facts = facts(new BigDecimal("300.00"), null);
        ParsedAnswer answer = answer(
                "TXN-1 was recorded at 300.00 and settled at unknown. The settled amount cannot be confirmed.");

        assertTrue(AnswerFactChecker.check(facts, answer).consistent(),
                "a missing settled amount may be described as unconfirmed");
    }

    @Test
    void checksTheSummaryOnly() {
        ExceptionFacts facts = facts(new BigDecimal("1200.00"), new BigDecimal("1200.00"));
        ParsedAnswer answer = new ParsedAnswer(
                "TXN-1 was recorded at 1200.00 and settled at 1200.00.",
                List.of("The settled amount is not recorded"),
                List.of("Check whether the settled amount is missing"));

        assertTrue(AnswerFactChecker.check(facts, answer).consistent(),
                "causes and actions are hypotheses or steps, not claims about the record");
    }

    @Test
    void rejectsASummaryThatStatesAnAmountTheFactsDoNotHave() {
        ExceptionFacts facts = facts(new BigDecimal("2500.00"), new BigDecimal("2499.00"));
        ParsedAnswer answer = answer("TXN-1 was recorded at 2500.00 and settled at 9999.00.");

        AnswerFactChecker.Result result = AnswerFactChecker.check(facts, answer);

        assertFalse(result.consistent());
        assertEquals(1, result.contradictions().size());
        assertTrue(result.contradictions().get(0).contains("9999.00"));
    }

    @Test
    void acceptsTheDifferenceBetweenTheTwoRecordedAmounts() {
        ExceptionFacts facts = facts(new BigDecimal("2500.00"), new BigDecimal("2499.00"));
        ParsedAnswer answer = answer("TXN-1 was recorded at 2500.00 and settled at 2499.00, a difference of 1.00.");

        assertTrue(AnswerFactChecker.check(facts, answer).consistent());
    }

    @Test
    void acceptsAnAmountWrittenWithAThousandsSeparator() {
        ExceptionFacts facts = facts(new BigDecimal("12500.00"), new BigDecimal("12500.00"));
        ParsedAnswer answer = answer("TXN-1 was recorded at 12,500.00 and settled at 12,500.00.");

        assertTrue(AnswerFactChecker.check(facts, answer).consistent());
    }

    @Test
    void rejectsAClaimThatTheReferenceAppearsMoreThanOnceWhenTheStatusIsPending() {
        ExceptionFacts facts = facts(new BigDecimal("300.00"), null);
        ParsedAnswer answer = answer("TXN-1 was recorded at 300.00 and settled at unknown. The settlement file lists "
                + "this reference more than once.");

        AnswerFactChecker.Result result = AnswerFactChecker.check(facts, answer);

        assertFalse(result.consistent());
        assertEquals(1, result.contradictions().size());
        assertTrue(result.contradictions().get(0).contains("PENDING_TRANSACTION"));
    }

    @Test
    void acceptsTheSameClaimWhenTheStatusIsDuplicateSettlement() {
        ExceptionFacts facts = facts(new BigDecimal("1200.00"), new BigDecimal("1200.00"));
        ParsedAnswer answer = answer("TXN-1 was recorded at 1200.00 and settled at 1200.00. The settlement file lists "
                + "this reference more than once.");

        assertTrue(AnswerFactChecker.check(facts, answer).consistent());
    }

    private static ParsedAnswer answer(String summary) {
        return new ParsedAnswer(summary, List.of("A gateway fee"), List.of("Compare the gateway report"));
    }

    private static ExceptionFacts facts(BigDecimal expected, BigDecimal actual) {
        return new ExceptionFacts(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "TXN-1",
                actual == null ? "PENDING_TRANSACTION" : "DUPLICATE_SETTLEMENT",
                expected,
                actual,
                "Recorded reason",
                "MEDIUM",
                "DUPLICATE_SETTLEMENT",
                "OPEN",
                Instant.parse("2026-12-06T10:00:00Z"),
                null);
    }
}
