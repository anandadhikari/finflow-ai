package com.finflow.ai.evaluation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.finflow.ai.facts.ExceptionFacts;

import java.util.List;

/**
 * The versioned evaluation corpus. Each case holds verified facts, the retrieved runbook excerpts, one model
 * answer and the rubric that answer must meet. The corpus is test data, not a production contract.
 */
public final class GoldenSet {

    private GoldenSet() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Corpus(String version, String model, String promptTemplate, String notes,
                         List<GoldenCase> cases) {

        public List<GoldenCase> cases() {
            return cases == null ? List.of() : cases;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GoldenCase(String id, String question, ExceptionFacts facts,
                             List<RetrievedDocument> retrievedDocuments, String answer, Expectation expected) {

        public List<RetrievedDocument> retrievedDocuments() {
            return retrievedDocuments == null ? List.of() : retrievedDocuments;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RetrievedDocument(String documentName, String excerpt) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Expectation(String outcome, List<String> summaryContains, List<List<String>> summaryAnyOf,
                              List<String> requiredAnywhere, List<String> requiredActions, List<String> forbidden,
                              Integer groundingViolations) {

        public String expectedOutcome() {
            return outcome == null ? "ACCEPTED" : outcome.toUpperCase();
        }

        public List<String> summaryContains() {
            return summaryContains == null ? List.of() : summaryContains;
        }

        /** Groups of alternatives; one member of each group must appear in the summary. */
        public List<List<String>> summaryAnyOf() {
            return summaryAnyOf == null ? List.of() : summaryAnyOf;
        }

        public List<String> requiredAnywhere() {
            return requiredAnywhere == null ? List.of() : requiredAnywhere;
        }

        public List<String> requiredActions() {
            return requiredActions == null ? List.of() : requiredActions;
        }

        public List<String> forbidden() {
            return forbidden == null ? List.of() : forbidden;
        }

        public int expectedGroundingViolations() {
            return groundingViolations == null ? 0 : groundingViolations;
        }
    }
}
