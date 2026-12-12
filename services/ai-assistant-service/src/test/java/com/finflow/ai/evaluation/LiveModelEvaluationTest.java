package com.finflow.ai.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.ai.facts.ExceptionFacts;
import com.finflow.ai.investigation.InvestigationAnswerParser;
import com.finflow.ai.investigation.InvestigationPrompts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Optional live run of the same corpus against a local Ollama model. It is skipped unless
 * {@code FINFLOW_EVAL_LIVE=true}, so CI stays independent of a model server. The run writes the answers and the
 * measured checks to {@code target/ai-eval/report.json}; it asserts that the model answered, not that the answers
 * are correct, because a live answer varies between runs and must not gate the build.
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
        for (GoldenSet.GoldenCase goldenCase : corpus.cases()) {
            String systemPrompt = prompts.systemPrompt(factsBlock(goldenCase.facts()),
                    contextBlock(goldenCase.retrievedDocuments()));
            String answer = chat(client, baseUrl, model, timeout, systemPrompt,
                    prompts.userPrompt(goldenCase.question()));
            GoldenSet.Expectation contractOnly = new GoldenSet.Expectation(
                    "ACCEPTED", List.of(), List.of(), List.of(), List.of(), 0);
            GoldenSet.GoldenCase live = new GoldenSet.GoldenCase(goldenCase.id(), goldenCase.question(),
                    goldenCase.facts(), goldenCase.retrievedDocuments(), answer, contractOnly);
            AnswerEvaluator.CaseResult result = evaluator.evaluate(live, parser);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", goldenCase.id());
            row.put("outcome", result.actualOutcome());
            row.put("groundingViolations", result.groundingViolations());
            row.put("answer", answer);
            results.add(row);
            System.out.printf("  %-52s %-8s %s%n", result.id(), result.actualOutcome(),
                    result.groundingViolations().isEmpty() ? "grounded" : result.groundingViolations());
        }

        Path report = Path.of("target", "ai-eval", "report.json");
        Files.createDirectories(report.getParent());
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("corpusVersion", corpus.version());
        document.put("model", model);
        document.put("baseUrl", baseUrl);
        document.put("results", results);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(report.toFile(), document);
        System.out.println("Live evaluation written to " + report.toAbsolutePath());

        assertFalse(results.isEmpty(), "the corpus must contain cases");
        for (Map<String, Object> row : results) {
            assertNotNull(row.get("answer"), "the model must answer case " + row.get("id"));
        }
    }

    private static String chat(HttpClient client, String baseUrl, String model, Duration timeout,
                               String systemPrompt, String userPrompt) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("model", model);
        request.put("stream", false);
        request.put("options", Map.of("temperature", 0.1));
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

    private static String factsBlock(ExceptionFacts facts) {
        return """
                exception id: %s
                transaction reference: %s
                match status: %s
                expected amount: %s
                settled amount: %s
                recorded mismatch reason: %s
                severity: %s
                exception status: %s
                """.formatted(
                facts.id(),
                text(facts.transactionReference()),
                text(facts.matchStatus()),
                money(facts.expectedAmount()),
                money(facts.actualAmount()),
                text(facts.mismatchReason()),
                text(facts.severity()),
                text(facts.status()));
    }

    private static String contextBlock(List<GoldenSet.RetrievedDocument> documents) {
        if (documents.isEmpty()) {
            return "(no documentation was retrieved)";
        }
        StringBuilder block = new StringBuilder();
        for (int index = 0; index < documents.size(); index++) {
            GoldenSet.RetrievedDocument document = documents.get(index);
            block.append('[').append(index + 1).append("] ").append(document.documentName())
                    .append(" (RUNBOOK)\n").append(document.excerpt()).append('\n');
        }
        return block.toString().strip();
    }

    private static String money(BigDecimal amount) {
        return amount == null ? "unknown" : amount.toPlainString();
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

}
