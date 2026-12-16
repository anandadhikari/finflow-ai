package com.finflow.ai.evaluation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.finflow.ai.facts.ExceptionFacts;

import java.util.List;

/**
 * The labelled question-and-answer set. Unlike {@link GoldenSet}, each case holds a reference answer written by a
 * person from the verified facts, plus the points that answer must state. A model answer is scored by how many of
 * those points it states and by whether it invents a number, a reference or a status.
 *
 * <p>The owner reviewed and accepted the reference answers on 2026-12-16, so a score from this set is point
 * agreement with the reviewed label set, not a certified accuracy figure.
 */
public final class LabelledSet {

    private LabelledSet() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Set(String version, String labelledBy, String model, String promptTemplate, String notes,
                      List<LabelledCase> cases) {

        public List<LabelledCase> cases() {
            return cases == null ? List.of() : cases;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LabelledCase(String id, String question, ExceptionFacts facts,
                               List<GoldenSet.RetrievedDocument> documents, Reference reference,
                               List<List<String>> mustState, List<String> mustNotSay) {

        public List<GoldenSet.RetrievedDocument> documents() {
            return documents == null ? List.of() : documents;
        }

        /** Groups of accepted wording; a summary must state one member of every group. */
        public List<List<String>> mustState() {
            return mustState == null ? List.of() : mustState;
        }

        public List<String> mustNotSay() {
            return mustNotSay == null ? List.of() : mustNotSay;
        }

        /** The reference answer as the JSON string the parser expects. */
        public String referenceJson(com.fasterxml.jackson.databind.ObjectMapper mapper) {
            try {
                return mapper.writeValueAsString(java.util.Map.of(
                        "summary", reference.summary(),
                        "possibleCauses", reference.possibleCauses() == null ? List.of() : reference.possibleCauses(),
                        "recommendedActions",
                        reference.recommendedActions() == null ? List.of() : reference.recommendedActions()));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("the reference answer of " + id + " is not serialisable", e);
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Reference(String summary, List<String> possibleCauses, List<String> recommendedActions) {
    }
}
