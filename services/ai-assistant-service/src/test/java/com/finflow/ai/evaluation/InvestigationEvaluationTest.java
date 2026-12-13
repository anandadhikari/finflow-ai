package com.finflow.ai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.ai.investigation.InvestigationAnswerParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the versioned evaluation corpus through the real answer parser and the grounding rubric. This test needs no
 * database, no Kafka and no Ollama, so it runs in CI and fails when the prompt/parser contract or the
 * anti-hallucination guard changes behaviour. It measures contract and grounding only; it is not an accuracy
 * measurement of a live model.
 */
class InvestigationEvaluationTest {

    private static final String CORPUS = "/evaluation/golden-set.json";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final InvestigationAnswerParser parser = new InvestigationAnswerParser(objectMapper);
    private final AnswerEvaluator evaluator = new AnswerEvaluator();

    @Test
    void everyGoldenCaseMeetsItsRubric() throws Exception {
        GoldenSet.Corpus corpus = corpus();
        assertNotNull(corpus.version(), "the corpus must be versioned");
        assertNotNull(corpus.model(), "the corpus must name the model it targets");
        assertEquals("prompts/investigation-v3.st", corpus.promptTemplate(),
                "a corpus targets exactly one prompt template version");
        assertTrue(corpus.cases().size() >= 10, "the corpus must keep its coverage of answer shapes");

        AnswerEvaluator.Report report = evaluator.evaluateAll(corpus, parser);
        print(report);

        if (!report.allPassed()) {
            String failures = report.failedCases().stream()
                    .map(result -> result.id() + " -> " + result.failures())
                    .collect(Collectors.joining("\n"));
            throw new AssertionError("The evaluation corpus has failing cases:\n" + failures);
        }
        assertTrue(report.accepted() > 0 && report.rejected() > 0,
                "the corpus must cover both accepted answers and fallbacks");
    }

    private GoldenSet.Corpus corpus() throws Exception {
        try (InputStream input = getClass().getResourceAsStream(CORPUS)) {
            assertNotNull(input, "the evaluation corpus %s is missing".formatted(CORPUS));
            return objectMapper.readValue(input, GoldenSet.Corpus.class);
        }
    }

    private static void print(AnswerEvaluator.Report report) {
        System.out.printf(
                "AI evaluation corpus %s: %d/%d cases passed (%d accepted, %d fallback, "
                        + "%d grounding violation(s), all expected by the corpus)%n",
                report.corpusVersion(), report.passedCases(), report.cases(),
                report.accepted(), report.rejected(), report.groundingViolations());
        report.results().forEach(result -> System.out.printf("  %-52s %-8s %s%n",
                result.id(), result.actualOutcome(), result.passed() ? "PASS" : "FAIL"));
    }
}
