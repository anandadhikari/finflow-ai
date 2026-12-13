package com.finflow.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.ai.facts.ExceptionFacts;
import com.finflow.ai.facts.ExceptionFactsNotFoundException;
import com.finflow.ai.facts.ExceptionFactsProvider;
import com.finflow.ai.llm.AnswerGenerator;
import com.finflow.ai.llm.TextEmbedder;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The pipeline over a real pgvector database with a deterministic embedder and chat model, so the test proves the
 * contract and the fallbacks without an Ollama server.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@Import(AiAssistantIntegrationTest.Fakes.class)
@WithMockUser(username = "admin.bob", roles = "ADMIN")
class AiAssistantIntegrationTest {

    private static final String RUNBOOK = """
            Settlement amount mismatch runbook.
            Compare the gateway settlement report with the transaction history before closing the exception.
            If the difference is a documented gateway fee, record the fee reference in the resolution notes.
            """;

    private static final String VALID_ANSWER = """
            {"summary":"The settled amount is 1.00 lower than the recorded amount.",
             "possibleCauses":["A gateway fee was deducted","The gateway recorded a different amount"],
             "recommendedActions":["Compare the gateway report with the transaction history"]}
            """;

    static final AtomicReference<ExceptionFacts> FACTS = new AtomicReference<>();
    static final AtomicReference<Supplier<String>> ANSWER = new AtomicReference<>();
    static final AtomicReference<String> LAST_SYSTEM_PROMPT = new AtomicReference<>();
    static final AtomicBoolean EMBEDDINGS_DOWN = new AtomicBoolean(false);
    static final AtomicInteger MODEL_CALLS = new AtomicInteger();

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16"));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void resetFakes() {
        FACTS.set(null);
        ANSWER.set(() -> VALID_ANSWER);
        LAST_SYSTEM_PROMPT.set(null);
        EMBEDDINGS_DOWN.set(false);
        MODEL_CALLS.set(0);
    }

    @Test
    void reusesAnIdenticalQuestionWithinTheTtlWithoutCallingTheModelAgain() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));
        String question = "Why did this transaction fail reconciliation?";

        JsonNode first = investigate(exceptionId, question, 201);
        assertFalse(first.get("cached").asBoolean());
        assertEquals(1, MODEL_CALLS.get());

        JsonNode second = investigate(exceptionId, question, 201);
        assertTrue(second.get("cached").asBoolean(), "the second identical question must reuse the answer");
        assertEquals(1, MODEL_CALLS.get(), "the model must not be called for a cache hit");
        assertEquals(first.get("summary").asText(), second.get("summary").asText());
        assertNotEquals(first.get("investigationId").asText(), second.get("investigationId").asText(),
                "the cache hit is still audited as its own request");
    }

    @Test
    void doesNotShareACachedAnswerAcrossRoles() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));
        String question = "Why did this transaction fail reconciliation?";

        JsonNode asAdmin = investigateAs(exceptionId, question, "ADMIN", 201);
        assertFalse(asAdmin.get("cached").asBoolean());

        JsonNode asOperator = investigateAs(exceptionId, question, "OPERATOR", 201);
        assertFalse(asOperator.get("cached").asBoolean(),
                "an answer retrieved for an admin must not be reused for an operator");
        assertEquals(2, MODEL_CALLS.get());
    }

    @Test
    void doesNotReuseADegradedAnswer() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));
        String question = "What happened here?";
        ANSWER.set(() -> "I am not sure what happened.");

        JsonNode degraded = investigate(exceptionId, question, 201);
        assertTrue(degraded.get("degraded").asBoolean());

        ANSWER.set(() -> VALID_ANSWER);
        JsonNode recovered = investigate(exceptionId, question, 201);
        assertFalse(recovered.get("cached").asBoolean(), "a fallback answer must not be cached");
        assertFalse(recovered.get("degraded").asBoolean());
        assertEquals(2, MODEL_CALLS.get(), "the recovered model must be asked again");
    }

    @Test
    void ingestsARunbookAndSearchesIt() throws Exception {
        String name = "runbook-" + suffix() + ".md";
        String content = runbook(name);
        upload(name, content, 201);
        upload(name, content, 409);

        JsonNode found = search(content, "RUNBOOK");
        assertEquals(1, found.get("results").size());
        assertEquals(name, found.get("results").get(0).get("documentName").asText());
        assertTrue(found.get("results").get(0).get("similarity").asDouble() > 0.99,
                "searching with the chunk's own text must be almost identical");

        JsonNode otherType = search(content, "OTHER");
        assertEquals(0, otherType.get("results").size());
    }

    @Test
    void ingestsAPdfRunbookAndMakesItsTextSearchable() throws Exception {
        String name = "pdf-runbook-" + suffix() + ".pdf";
        String text = "PDF escalation procedure for settlement mismatches. Reference " + name;

        mockMvc.perform(multipart("/api/v1/ai/knowledge/upload")
                        .file(new MockMultipartFile("file", name, "application/pdf", pdf(text)))
                        .param("documentType", "RUNBOOK"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.characters").value(org.hamcrest.Matchers.greaterThan(0)));

        JsonNode found = search(text, "RUNBOOK");
        assertTrue(containsDocument(found, name), "the extracted PDF text must be searchable; got " + found);
    }

    @Test
    void rejectsAFileWithAPdfExtensionThatCannotBeParsed() throws Exception {
        mockMvc.perform(multipart("/api/v1/ai/knowledge/upload")
                        .file(new MockMultipartFile("file", "broken-" + suffix() + ".pdf", "application/pdf",
                                "this is not a pdf".getBytes(StandardCharsets.UTF_8)))
                        .param("documentType", "RUNBOOK"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void investigatesWithTheModelAndRecordsTheAudit() throws Exception {
        String runbook = "runbook-" + suffix() + ".md";
        upload(runbook, runbook(runbook), 201);

        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));

        JsonNode response = investigate(exceptionId, "Why did this transaction fail reconciliation?", 201);

        assertFalse(response.get("degraded").asBoolean());
        assertEquals("llama3.2", response.get("modelName").asText());
        assertEquals("AMOUNT_MISMATCH", response.get("category").asText());
        assertTrue(response.get("summary").asText().contains("1.00 lower"));
        assertEquals("A gateway fee was deducted", response.get("possibleCauses").get(0).asText());
        assertTrue(response.get("sources").toString().contains(runbook),
                "sources must name the retrieved document");
        assertTrue(LAST_SYSTEM_PROMPT.get().contains("TXN-ABCD1234"),
                "the prompt must contain the verified reference");
        assertTrue(LAST_SYSTEM_PROMPT.get().contains("Settlement amount mismatch"),
                "the prompt must contain the retrieved runbook excerpt");

        JsonNode stored = readTree(mockMvc.perform(get("/api/v1/ai/investigations/{id}",
                        response.get("investigationId").asText()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals(response.get("summary").asText(), stored.get("summary").asText());
        assertEquals(exceptionId.toString(), stored.get("exceptionId").asText());
    }

    @Test
    void fallsBackWhenTheModelAnswersWithProse() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));
        ANSWER.set(() -> "I think the gateway probably made a mistake, but I am not sure.");

        JsonNode response = investigate(exceptionId, "What happened here?", 201);

        assertTrue(response.get("degraded").asBoolean());
        assertEquals("fallback", response.get("modelName").asText());
        assertTrue(response.get("summary").asText().startsWith("The AI assistant is unavailable"));
        assertTrue(response.get("summary").asText().contains("2499.00"));
        assertTrue(response.get("possibleCauses").size() > 0);
    }

    @Test
    void fallsBackWhenTheModelFails() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));
        ANSWER.set(() -> {
            throw new IllegalStateException("ollama is down");
        });

        JsonNode response = investigate(exceptionId, "What happened here?", 201);

        assertTrue(response.get("degraded").asBoolean());
        assertEquals("fallback", response.get("modelName").asText());
    }

    @Test
    void answersFromTheModelWhenRetrievalIsUnavailable() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));
        EMBEDDINGS_DOWN.set(true);

        JsonNode response = investigate(exceptionId, "What happened here?", 201);

        assertFalse(response.get("degraded").asBoolean());
        assertEquals(0, response.get("sources").size(), "no sources when retrieval failed");
    }

    @Test
    void fallsBackWhenTheModelSaysARecordedAmountIsNotRecorded() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));
        ANSWER.set(() -> """
                {"summary":"TXN-ABCD1234 was recorded at 2500.00 and settled at 2499.00. The settled amount is not recorded.",
                 "possibleCauses":["A gateway fee was deducted"],
                 "recommendedActions":["Compare the gateway report with the transaction history"]}
                """);

        JsonNode response = investigate(exceptionId, "What happened here?", 201);

        assertTrue(response.get("degraded").asBoolean(), "a contradiction with the facts must not reach the operator");
        assertEquals("fallback", response.get("modelName").asText());
        assertFalse(response.get("summary").asText().contains("not recorded"));
    }

    @Test
    void returnsNotFoundWhenTheExceptionDoesNotExist() throws Exception {
        investigate(UUID.randomUUID(), "Why?", 404);
    }

    @Test
    void rejectsAnInvestigationWithoutAQuestion() throws Exception {
        UUID exceptionId = UUID.randomUUID();
        FACTS.set(facts(exceptionId));

        mockMvc.perform(post("/api/v1/ai/investigations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exceptionId\":\"%s\",\"question\":\"  \"}".formatted(exceptionId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("question"));
    }

    @Test
    @WithMockUser(username = "ops.alice", roles = "OPERATOR")
    void operatorsCanSearchButOnlyAdminsChangeTheKnowledgeBase() throws Exception {
        mockMvc.perform(post("/api/v1/ai/knowledge/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"anything\",\"topK\":1}"))
                .andExpect(status().isOk());

        mockMvc.perform(multipart("/api/v1/ai/knowledge/upload")
                        .file(new MockMultipartFile("file", "operator.md", "text/markdown",
                                "Operator upload attempt".getBytes(StandardCharsets.UTF_8)))
                        .param("documentType", "RUNBOOK"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void restrictsRetrievalToTheCallersRole() throws Exception {
        String name = "admin-only-" + suffix() + ".md";
        String content = "Admin-only escalation procedure. Document reference: " + name;
        JsonNode uploaded = uploadResponse(name, content, "ADMIN", 201);
        assertEquals(List.of("ADMIN"), objectMapper.convertValue(uploaded.get("allowedRoles"),
                objectMapper.getTypeFactory().constructCollectionType(List.class, String.class)));

        JsonNode asAdmin = searchAs(content, "RUNBOOK", "ADMIN");
        assertTrue(containsDocument(asAdmin, name), "an admin must retrieve the document; got " + asAdmin);

        JsonNode asOperator = searchAs(content, "RUNBOOK", "OPERATOR");
        assertFalse(containsDocument(asOperator, name),
                "an operator must not retrieve a document restricted to ADMIN; got " + asOperator);
    }

    @Test
    void rejectsAnUnknownRetrievalRoleOnUpload() throws Exception {
        upload("role-" + suffix() + ".md", "A runbook", "OPERATOR,AUDITOR", 400);
    }

    @Test
    void returnsNotFoundForAnUnknownInvestigation() throws Exception {
        mockMvc.perform(get("/api/v1/ai/investigations/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    private JsonNode investigate(UUID exceptionId, String question, int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/ai/investigations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"exceptionId":"%s","question":"%s"}
                                """.formatted(exceptionId, question)))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void upload(String name, String content, int expectedStatus) throws Exception {
        upload(name, content, null, expectedStatus);
    }

    private void upload(String name, String content, String roles, int expectedStatus) throws Exception {
        uploadResponse(name, content, roles, expectedStatus);
    }

    private JsonNode uploadResponse(String name, String content, String roles, int expectedStatus)
            throws Exception {
        var request = multipart("/api/v1/ai/knowledge/upload")
                .file(new MockMultipartFile("file", name, "text/markdown",
                        content.getBytes(StandardCharsets.UTF_8)))
                .param("documentType", "RUNBOOK");
        if (roles != null) {
            request = request.param("roles", roles);
        }
        MvcResult result = mockMvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode search(String query, String documentType) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/ai/knowledge/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"query":"%s","topK":1,"documentType":"%s"}
                                """.formatted(query.replace("\n", " "), documentType)))
                .andExpect(status().isOk())
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode investigateAs(UUID exceptionId, String question, String role, int expectedStatus)
            throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/ai/investigations")
                        .with(as(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"exceptionId":"%s","question":"%s"}
                                """.formatted(exceptionId, question)))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode searchAs(String query, String documentType, String role) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/ai/knowledge/search")
                        .with(as(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"query":"%s","topK":20,"documentType":"%s"}
                                """.formatted(query.replace("\n", " "), documentType)))
                .andExpect(status().isOk())
                .andReturn();
        return readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static byte[] pdf(String text) throws IOException {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 700);
                content.showText(text);
                content.endText();
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private static boolean containsDocument(JsonNode searchResponse, String documentName) {
        for (JsonNode result : searchResponse.get("results")) {
            if (documentName.equals(result.get("documentName").asText())) {
                return true;
            }
        }
        return false;
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
        return authentication(new UsernamePasswordAuthenticationToken(
                role.toLowerCase() + ".user", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception exception) {
            throw new IllegalStateException("Unreadable response", exception);
        }
    }

    private static String runbook(String name) {
        return RUNBOOK + "Document reference: " + name;
    }

    private static ExceptionFacts facts(UUID exceptionId) {
        return new ExceptionFacts(
                exceptionId,
                UUID.randomUUID(),
                "TXN-ABCD1234",
                "AMOUNT_MISMATCH",
                new BigDecimal("2500.00"),
                new BigDecimal("2499.00"),
                "Settlement amount differs from the transaction amount",
                "HIGH",
                "AMOUNT_MISMATCH",
                "OPEN",
                Instant.parse("2026-12-06T10:00:00Z"),
                null);
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {

        @Bean
        @Primary
        TextEmbedder fakeEmbedder() {
            return text -> {
                if (EMBEDDINGS_DOWN.get()) {
                    throw new IllegalStateException("embedding model is down");
                }
                float[] vector = new float[768];
                vector[Math.floorMod(text.hashCode(), 768)] = 1f;
                return vector;
            };
        }

        @Bean
        @Primary
        AnswerGenerator fakeAnswerGenerator() {
            return (systemPrompt, userPrompt) -> {
                MODEL_CALLS.incrementAndGet();
                LAST_SYSTEM_PROMPT.set(systemPrompt);
                return ANSWER.get().get();
            };
        }

        @Bean
        @Primary
        ExceptionFactsProvider fakeFactsProvider() {
            return exceptionId -> {
                ExceptionFacts facts = FACTS.get();
                if (facts == null || !facts.id().equals(exceptionId)) {
                    throw new ExceptionFactsNotFoundException(exceptionId);
                }
                return facts;
            };
        }
    }
}
