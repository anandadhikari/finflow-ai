package com.finflow.ai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.ai.investigation.InvestigationAnswerParser;
import com.finflow.ai.investigation.InvestigationPromptInputs;
import com.finflow.ai.investigation.InvestigationPrompts;
import com.finflow.ai.investigation.ParsedAnswer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scores answers against the labelled question-and-answer set.
 *
 * <p>Offline, the run checks the labels themselves: every reference answer must parse, must state every required
 * point and must invent no amount, reference or status. A vague answer must fail the same check, so the set is
 * shown to tell a complete answer from an empty one.
 *
 * <p>With {@code FINFLOW_EVAL_LIVE=true} the run sends the same questions to a local Ollama model and reports what
 * share of the required points the model answers state. That share is point agreement with the reviewed label
 * set. The owner reviewed and accepted the reference answers on 2026-12-16; the figure is not an accuracy
 * measure.
 *
 * <pre>
 * FINFLOW_EVAL_LIVE=true AI_EVAL_OLLAMA_URL=http://localhost:11434 AI_EVAL_MODEL=llama3.2 \
 *   mvn -pl services/ai-assistant-service test -Dtest=LabelledAnswerEvaluationTest -DargLine=-Xmx1500m
 * </pre>
 */
class LabelledAnswerEvaluationTest {

    private static final String LABELS = "/evaluation/labelled-qa.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final InvestigationAnswerParser parser = new InvestigationAnswerParser(MAPPER);
    private final AnswerEvaluator evaluator = new AnswerEvaluator();

    @Test
    void everyReferenceAnswerStatesItsPointsAndInventsNothing() throws Exception {
        LabelledSet.Set labels = labels();
        assertNotNull(labels.version(), "the labelled set must be versioned");
        assertNotNull(labels.labelledBy(), "the labelled set must name who wrote the labels");
        assertTrue(labels.cases().size() >= 10, "the labelled set must keep at least ten cases");

        List<String> failures = new ArrayList<>();
        for (LabelledSet.LabelledCase labelledCase : labels.cases()) {
            AnswerEvaluator.CaseResult result = evaluator.evaluate(asGoldenCase(labelledCase), parser);
            if (!result.passed()) {
                failures.add(labelledCase.id() + " -> " + result.failures());
            }
        }
        assertTrue(failures.isEmpty(), "the reference answers must meet their own points:\n"
                + String.join("\n", failures));
    }

    /**
     * The same check must reject an answer that states nothing. Without this, a passing label set could mean only
     * that the matcher accepts every answer.
     */
    @Test
    void aVagueAnswerFailsEveryCase() throws Exception {
        List<String> accepted = new ArrayList<>();
        for (LabelledSet.LabelledCase labelledCase : labels().cases()) {
            GoldenSet.GoldenCase vague = new GoldenSet.GoldenCase(labelledCase.id(), labelledCase.question(),
                    labelledCase.facts(), labelledCase.documents(),
                    "{\"summary\":\"Something is wrong.\",\"possibleCauses\":[\"A problem\"],"
                            + "\"recommendedActions\":[\"Check it\"]}",
                    new GoldenSet.Expectation("ACCEPTED", List.of(), List.of(List.of("nothing-matches-this")),
                            List.of(), List.of(), labelledCase.mustNotSay(), 0));
            if (evaluator.evaluate(vague, parser).passed()) {
                accepted.add(labelledCase.id());
            }
        }
        assertTrue(accepted.isEmpty(), "a vague answer must fail these cases: " + accepted);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "FINFLOW_EVAL_LIVE", matches = "(?i)true")
    void recordsLiveAgreementWithTheLabelledAnswers() throws Exception {
        LabelledSet.Set labels = labels();
        InvestigationPrompts prompts = new InvestigationPrompts();
        String baseUrl = environment("AI_EVAL_OLLAMA_URL", "http://localhost:11434");
        String model = environment("AI_EVAL_MODEL", labels.model());
        Duration timeout = Duration.ofSeconds(Long.parseLong(environment("AI_EVAL_TIMEOUT_SECONDS", "120")));
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

        List<Map<String, Object>> results = new ArrayList<>();
        int pointsStated = 0;
        int pointsTotal = 0;
        int casesFullyStated = 0;
        int groundingViolations = 0;
        int modelErrors = 0;
        long modelMillisTotal = 0;
        for (LabelledSet.LabelledCase labelledCase : labels.cases()) {
            String systemPrompt = prompts.systemPrompt(
                    InvestigationPromptInputs.factsBlock(labelledCase.facts()),
                    InvestigationPromptInputs.contextBlock(excerpts(labelledCase)));
            long startedAt = System.nanoTime();
            String answer;
            String error = null;
            try {
                answer = chat(client, baseUrl, model, timeout, systemPrompt,
                        prompts.userPrompt(labelledCase.question()));
            } catch (Exception e) {
                // A slow or unreachable model is a real outcome: production falls back. Record the case as a miss
                // and keep measuring the rest of the set.
                answer = null;
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            long modelMillis = (System.nanoTime() - startedAt) / 1_000_000;
            modelMillisTotal += modelMillis;

            Optional<ParsedAnswer> parsed = answer == null ? Optional.empty() : parser.parse(answer);
            List<String> unmatched = parsed
                    .map(value -> unmatchedGroups(labelledCase, value.summary()))
                    .orElseGet(() -> labelledCase.mustState().stream()
                            .map(group -> "one of " + group)
                            .toList());
            int matched = labelledCase.mustState().size() - unmatched.size();
            pointsStated += matched;
            pointsTotal += labelledCase.mustState().size();
            if (unmatched.isEmpty()) {
                casesFullyStated++;
            }

            // Grounding is checked with the real evaluator: a live answer may invent no amount, reference or status.
            AnswerEvaluator.CaseResult grounding = answer == null ? null : evaluator.evaluate(
                    new GoldenSet.GoldenCase(labelledCase.id(), labelledCase.question(), labelledCase.facts(),
                            labelledCase.documents(), answer,
                            new GoldenSet.Expectation("ACCEPTED", List.of(), List.of(), List.of(), List.of(),
                                    List.of(), 0)),
                    parser);
            List<String> violations = grounding == null ? List.of() : grounding.groundingViolations();
            groundingViolations += violations.size();
            if (error != null) {
                modelErrors++;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", labelledCase.id());
            row.put("parsed", parsed.isPresent());
            row.put("pointsStated", matched);
            row.put("pointsTotal", labelledCase.mustState().size());
            row.put("unmatchedPoints", unmatched);
            row.put("groundingViolations", violations);
            row.put("modelMillis", modelMillis);
            row.put("error", error);
            row.put("answer", answer);
            results.add(row);
            System.out.printf("  %-28s points=%d/%d grounded=%s unmatched=%s error=%s%n", labelledCase.id(),
                    matched, labelledCase.mustState().size(), violations.isEmpty(), unmatched, error);
        }

        double agreement = pointsTotal == 0 ? 0.0 : (100.0 * pointsStated) / pointsTotal;
        Path report = Path.of("target", "ai-eval", "labelled-report.json");
        Files.createDirectories(report.getParent());
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("labelSetVersion", labels.version());
        document.put("labelledBy", labels.labelledBy());
        document.put("promptTemplate", labels.promptTemplate());
        document.put("model", model);
        document.put("generatedAt", Instant.now().toString());
        document.put("cases", labels.cases().size());
        document.put("casesFullyStated", casesFullyStated);
        document.put("pointsStated", pointsStated);
        document.put("pointsTotal", pointsTotal);
        document.put("pointAgreementPercent", Math.round(agreement * 10.0) / 10.0);
        document.put("groundingViolations", groundingViolations);
        document.put("modelErrors", modelErrors);
        document.put("modelMillisTotal", modelMillisTotal);
        document.put("note", "Point agreement is the share of the labelled points a model answer states. The "
                + "reference answers were reviewed and accepted by the owner on 2026-12-16, so this is point "
                + "agreement with the reviewed label set, not an accuracy figure.");
        document.put("results", results);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(report.toFile(), document);
        System.out.printf("Labelled set: %d/%d cases stated every point, %d/%d points stated (%.1f%%), "
                        + "%d grounding violation(s)%n", casesFullyStated, labels.cases().size(), pointsStated,
                pointsTotal, agreement, groundingViolations);
        System.out.println("Labelled evaluation written to " + report.toAbsolutePath());

        assertFalse(results.isEmpty(), "the labelled set must contain cases");
    }

    private static List<String> unmatchedGroups(LabelledSet.LabelledCase labelledCase, String summary) {
        String lower = summary.toLowerCase(Locale.ROOT);
        List<String> unmatched = new ArrayList<>();
        for (List<String> alternatives : labelledCase.mustState()) {
            boolean present = alternatives.stream()
                    .anyMatch(alternative -> lower.contains(alternative.toLowerCase(Locale.ROOT)));
            if (!present) {
                unmatched.add("one of " + alternatives);
            }
        }
        return unmatched;
    }

    /** The labelled case expressed as a corpus case, so the real rubric and grounding check score the reference. */
    private GoldenSet.GoldenCase asGoldenCase(LabelledSet.LabelledCase labelledCase) {
        return new GoldenSet.GoldenCase(labelledCase.id(), labelledCase.question(), labelledCase.facts(),
                labelledCase.documents(), labelledCase.referenceJson(MAPPER),
                new GoldenSet.Expectation("ACCEPTED", List.of(), labelledCase.mustState(), List.of(), List.of(),
                        labelledCase.mustNotSay(), 0));
    }

    private static List<InvestigationPromptInputs.Excerpt> excerpts(LabelledSet.LabelledCase labelledCase) {
        return labelledCase.documents().stream()
                .map(document -> new InvestigationPromptInputs.Excerpt(
                        document.documentName(), "RUNBOOK", document.excerpt()))
                .toList();
    }

    private static String chat(HttpClient client, String baseUrl, String model, Duration timeout,
                               String systemPrompt, String userPrompt) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("model", model);
        request.put("stream", false);
        request.put("format", "json");
        request.put("options", Map.of("temperature", 0.1, "num_predict", 512, "repeat_penalty", 1.3));
        request.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));

        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(baseUrl + "/api/chat"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        MAPPER.writeValueAsString(request), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), "Ollama must accept the chat request: " + response.body());
        String content = MAPPER.readTree(response.body()).path("message").path("content").asText();
        assertFalse(content.isBlank(), "Ollama returned an empty answer");
        return content;
    }

    private static LabelledSet.Set labels() throws Exception {
        try (InputStream input = LabelledAnswerEvaluationTest.class.getResourceAsStream(LABELS)) {
            assertNotNull(input, "the labelled set %s is missing".formatted(LABELS));
            return MAPPER.readValue(input, LabelledSet.Set.class);
        }
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
