package com.finflow.ai.investigation;

import com.finflow.ai.facts.ExceptionFacts;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Deterministic, fact-only answer used when the model is unavailable, too slow, or returns something that fails
 * validation (AGENTS.md rule 11, §8 "timeouts and fallbacks"). No model call, no invented numbers: the summary
 * is built from the stored facts and the steps come from a fixed playbook per match status.
 */
@Component
public class FallbackPlaybook {

    private static final String DEGRADED_PREFIX =
            "The AI assistant is unavailable, so this answer contains only the recorded facts. ";

    public ParsedAnswer degraded(ExceptionFacts facts) {
        ParsedAnswer factual = forFacts(facts);
        return new ParsedAnswer(
                DEGRADED_PREFIX + factual.summary(),
                factual.possibleCauses(),
                factual.recommendedActions());
    }

    public ParsedAnswer forFacts(ExceptionFacts facts) {
        String reference = facts.transactionReference() == null ? "unknown" : facts.transactionReference();
        String expected = money(facts.expectedAmount());
        String actual = money(facts.actualAmount());
        String status = facts.matchStatus() == null ? "UNKNOWN" : facts.matchStatus();

        return switch (status) {
            case "AMOUNT_MISMATCH" -> new ParsedAnswer(
                    "The settlement amount (%s) differs from the recorded transaction amount (%s) for %s."
                            .formatted(actual, expected, reference),
                    List.of("The gateway applied a settlement adjustment or fee",
                            "The gateway recorded a different amount than the platform",
                            "The settlement file was edited or contains the wrong line"),
                    List.of("Compare the gateway settlement report with the transaction history for this reference",
                            "Ask the gateway to confirm the settled amount before closing the exception",
                            "Resolve the exception with the outcome of that check"));

            case "MISSING_INTERNAL" -> new ParsedAnswer(
                    "No transaction exists for reference %s, but the settlement reports %s."
                            .formatted(reference, actual),
                    List.of("The payment was created outside this platform",
                            "The settlement file contains a mistyped or truncated reference",
                            "The transaction exists but has not been projected from its events yet"),
                    List.of("Search the transaction service for the reference and for similar references",
                            "If the reference is wrong, ask the gateway to correct the file",
                            "Resolve the exception once the source of the line is known"));

            case "MISSING_IN_SETTLEMENT" -> new ParsedAnswer(
                    "Transaction %s settled internally for %s but has no line in this settlement batch."
                            .formatted(reference, expected),
                    List.of("The gateway has not settled the transaction yet",
                            "The transaction settled after the settlement file was produced",
                            "The settlement file covers a different source or date"),
                    List.of("Check the next settlement file for this reference",
                            "Confirm with the gateway whether the transaction was settled",
                            "Reconcile the batch that covers the actual settlement date"));

            case "DUPLICATE_SETTLEMENT" -> new ParsedAnswer(
                    "Reference %s appears more than once in the settlement file (settled amount %s)."
                            .formatted(reference, actual),
                    List.of("The file contains the same reference twice",
                            "The gateway reported a split settlement without distinct references"),
                    List.of("Confirm with the gateway which line is authoritative",
                            "Ask for a corrected settlement file if the duplicate is a reporting error",
                            "Resolve the exception after the correction is applied"));

            case "PENDING_TRANSACTION" -> new ParsedAnswer(
                    "Transaction %s has not reached SUCCESS, so the settled amount cannot be confirmed."
                            .formatted(reference),
                    List.of("The payment is still processing or was retried",
                            "The payment failed and the gateway nevertheless reports it as settled"),
                    List.of("Check the payment status and its attempt history",
                            "Reconcile again once the transaction reaches a final state",
                            "Escalate to the gateway if the transaction stays pending"));

            case "PENDING_SETTLEMENT" -> new ParsedAnswer(
                    "The settlement source still reports a pending line for reference %s." .formatted(reference),
                    List.of("The gateway has not finalised the settlement",
                            "The settlement file was produced before the settlement completed"),
                    List.of("Wait for the final settlement file that covers this reference",
                            "Confirm the expected settlement date with the gateway"));

            default -> new ParsedAnswer(
                    "Reconciliation exception %s for reference %s has status %s."
                            .formatted(facts.id(), reference, status),
                    List.of("The finding needs an operator review"),
                    List.of("Open the batch results for this exception and compare the amounts",
                            "Resolve the exception once the cause is confirmed"));
        };
    }

    private static String money(BigDecimal amount) {
        return amount == null ? "unknown" : amount.toPlainString();
    }
}
