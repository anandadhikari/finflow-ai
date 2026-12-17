package com.finflow.ai.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.ai.investigation.AnswerFactChecker;
import com.finflow.ai.investigation.FallbackPlaybook;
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
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Optional live run of the same corpus against a local Ollama model. It is skipped unless
 * {@code FINFLOW_EVAL_LIVE=true}, so CI stays independent of a model server. The run writes the answers and the
 * measured checks to {@code target/ai-eval/report.json}.
 *
 * <p>The prompt is built by {@link InvestigationPromptInputs}, the same class production uses, so the model sees
 * the same facts and context block an operator request produces. Each answer is scored twice: the rubric content
 * check ({@link AnswerEvaluator#evaluateContent}) and the grounding check. A live answer must have zero grounding
 * violations; the fixture's expected violation count is a property of the corpus fixture, not of a live answer.
 *
 * <pre>
 * FINFLOW_EVAL_LIVE=true AI_EVAL_OLLAMA_URL=http://localhost:11434 AI_EVAL_MODEL=llama3.2 \
 *   mvn -pl services/ai-assistant-service test -Dtest=LiveModelEvaluationTest
 * </pre>
 */
@EnabledIfEnvironmentVariable(named = "FINFLOW_EVAL_LIVE", matches = "(?i)true")
class LiveModelEvaluationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void recordsLiveAnswersAndReportsTheChecks() throws Exception {
        GoldenSet.Corpus corpus = corpus();
        InvestigationPrompts prompts = new InvestigationPrompts();
        InvestigationAnswerParser parser = new InvestigationAnswerParser(MAPPER);
        AnswerEvaluator evaluator = new AnswerEvaluator();

        String baseUrl = environment("AI_EVAL_OLLAMA_URL", "http://localhost:11434");
        String model = environment("AI_EVAL_MODEL", corpus.model());
        Duration timeout = Duration.ofSeconds(Long.parseLong(environment("AI_EVAL_TIMEOUT_SECONDS", "120")));
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

        List<Map<String, Object>> results = new ArrayList<>();
        int passed = 0;
        int groundingViolations = 0;
        long modelMillisTotal = 0;
        for (GoldenSet.GoldenCase goldenCase : corpus.cases()) {
            String systemPrompt = prompts.systemPrompt(
                    InvestigationPromptInputs.factsBlock(goldenCase.facts()),
                    InvestigationPromptInputs.contextBlock(excerpts(goldenCase)));
            long startedAt = System.nanoTime();
            String modelAnswer = chat(client, baseUrl, model, timeout, systemPrompt,
                    prompts.userPrompt(goldenCase.question()));
            long modelMillis = (System.nanoTime() - startedAt) / 1_000_000;

            // Java validates the answer against the facts, exactly as InvestigationService does. A contradictory
            // answer is discarded and the deterministic fallback is what an operator would receive.
            String answer = modelAnswer;
            boolean rejected = false;
            List<String> contradictions = List.of();
            Optional<ParsedAnswer> parsed = parser.parse(modelAnswer);
            if (parsed.isPresent()) {
                AnswerFactChecker.Result check = AnswerFactChecker.check(goldenCase.facts(), parsed.get());
                if (!check.consistent()) {
                    rejected = true;
                    contradictions = check.contradictions();
                    ParsedAnswer fallback = new FallbackPlaybook().degraded(goldenCase.facts());
                    answer = MAPPER.writeValueAsString(Map.of(
                            "summary", fallback.summary(),
                            "possibleCauses", fallback.possibleCauses(),
                            "recommendedActions", fallback.recommendedActions()));
                }
            }

            GoldenSet.Expectation contractAndGroundingOnly = new GoldenSet.Expectation(
                    "ACCEPTED", List.of(), List.of(), List.of(), List.of(), List.of(), 0);
            GoldenSet.GoldenCase live = new GoldenSet.GoldenCase(goldenCase.id(), goldenCase.question(),
                    goldenCase.facts(), goldenCase.retrievedDocuments(), answer, contractAndGroundingOnly);
            AnswerEvaluator.CaseResult result = evaluator.evaluate(live, parser);
            AnswerEvaluator.ContentResult content = evaluator.evaluateContent(goldenCase, answer, parser);

            boolean grounded = result.groundingViolations().isEmpty();
            boolean accepted = "ACCEPTED".equals(result.actualOutcome());
            boolean casePassed = accepted && grounded && content.passed() && !rejected;
            if (casePassed) {
                passed++;
            }
            groundingViolations += result.groundingViolations().size();
            modelMillisTotal += modelMillis;

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", goldenCase.id());
            row.put("outcome", result.actualOutcome());
            row.put("rubricPassed", content.passed());
            row.put("rubricFailures", content.failures());
            row.put("groundingViolations", result.groundingViolations());
            row.put("rejected", rejected);
            row.put("factContradictions", contradictions);
            row.put("passed", casePassed);
            row.put("modelMillis", modelMillis);
            row.put("modelAnswer", modelAnswer);
            row.put("answer", answer);
            results.add(row);
            System.out.printf("  %-52s %-8s rubric=%s grounded=%s rejected=%s failures=%s%n",
                    result.id(), result.actualOutcome(), content.passed(), grounded, rejected, content.failures());
        }

        Path report = Path.of("target", "ai-eval", "report.json");
        Files.createDirectories(report.getParent());
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("corpusVersion", corpus.version());
        document.put("promptTemplate", corpus.promptTemplate());
        document.put("model", model);
        document.put("baseUrl", baseUrl);
        document.put("generatedAt", Instant.now().toString());
        document.put("cases", results.size());
        document.put("passed", passed);
        document.put("groundingViolations", groundingViolations);
        document.put("modelMillisTotal", modelMillisTotal);
        document.put("latencyNote", "modelMillis is the wall-clock time of one /api/chat call, not the latency of the "
                + "investigation endpoint");
        document.put("results", results);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(report.toFile(), document);
        System.out.printf("Live evaluation: %d/%d cases passed, %d grounding violation(s)%n",
                passed, results.size(), groundingViolations);
        System.out.println("Live evaluation written to " + report.toAbsolutePath());

        assertFalse(results.isEmpty(), "the corpus must contain cases");
        for (Map<String, Object> row : results) {
            assertNotNull(row.get("answer"), "the model must answer case " + row.get("id"));
        }
    }

    private static List<InvestigationPromptInputs.Excerpt> excerpts(GoldenSet.GoldenCase goldenCase) {
        return goldenCase.retrievedDocuments().stream()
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

        JsonNode body = MAPPER.readTree(response.body());
        String content = body.path("message").path("content").asText();
        assertFalse(content.isBlank(), "Ollama returned an empty answer");
        return content;
    }

    private static GoldenSet.Corpus corpus() throws Exception {
        try (InputStream input = LiveModelEvaluationTest.class
                .getResourceAsStream("/evaluation/golden-set.json")) {
            assertNotNull(input, "the evaluation corpus is missing");
            return MAPPER.readValue(input, GoldenSet.Corpus.class);
        }
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

}
