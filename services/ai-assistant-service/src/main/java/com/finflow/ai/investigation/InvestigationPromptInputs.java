package com.finflow.ai.investigation;

import com.finflow.ai.facts.ExceptionFacts;
import com.finflow.ai.knowledge.SearchHit;

import java.math.BigDecimal;
import java.util.List;

/**
 * Renders the two variable blocks of the investigation prompt: the verified facts and the retrieved context.
 *
 * <p>The same code path builds the production prompt and the evaluation prompt. Before this class existed the live
 * evaluation helper had its own copy of the formatting and drifted: it left out the {@code batch} and
 * {@code raised at} fact lines, so the model was evaluated on a prompt that production never sends. Both callers
 * now use these methods (ADR 0025).
 */
public final class InvestigationPromptInputs {

    /** At most this many retrieved excerpts reach the prompt. */
    public static final int MAX_HITS_IN_PROMPT = 5;
    /** Each excerpt is cut to this many characters so one long chunk cannot crowd out the facts. */
    public static final int MAX_CHARS_PER_EXCERPT = 1200;
    /** A recorded excerpt is shortened further, because the audit row is not a prompt. */
    public static final int MAX_CHARS_PER_STORED_EXCERPT = 400;

    private InvestigationPromptInputs() {
    }

    /** One retrieved excerpt in the shape the prompt needs, independent of the vector store. */
    public record Excerpt(String documentName, String documentType, String content) {

        public static Excerpt of(SearchHit hit) {
            return new Excerpt(hit.documentName(), hit.documentType(), hit.chunkContent());
        }
    }

    public static String factsBlock(ExceptionFacts facts) {
        return """
                exception id: %s
                transaction reference: %s
                match status: %s
                expected amount: %s
                settled amount: %s
                recorded mismatch reason: %s
                severity: %s
                exception status: %s
                batch: %s
                raised at: %s
                """.formatted(
                facts.id(),
                text(facts.transactionReference()),
                text(facts.matchStatus()),
                money(facts.expectedAmount()),
                money(facts.actualAmount()),
                text(facts.mismatchReason()),
                text(facts.severity()),
                text(facts.status()),
                facts.batchId() == null ? "unknown" : facts.batchId().toString(),
                facts.createdAt() == null ? "unknown" : facts.createdAt().toString());
    }

    public static String contextBlock(List<Excerpt> excerpts) {
        if (excerpts.isEmpty()) {
            return "(no documentation was retrieved)";
        }
        StringBuilder block = new StringBuilder();
        for (int index = 0; index < excerpts.size() && index < MAX_HITS_IN_PROMPT; index++) {
            Excerpt excerpt = excerpts.get(index);
            if (index > 0) {
                block.append('\n');
            }
            block.append('[').append(index + 1).append("] ")
                    .append(excerpt.documentName()).append(" (")
                    .append(text(excerpt.documentType(), "RUNBOOK")).append(")\n")
                    .append(truncate(excerpt.content(), MAX_CHARS_PER_EXCERPT))
                    .append('\n');
        }
        return block.toString().strip();
    }

    public static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }

    private static String text(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String money(BigDecimal amount) {
        return amount == null ? "unknown" : amount.toPlainString();
    }
}
