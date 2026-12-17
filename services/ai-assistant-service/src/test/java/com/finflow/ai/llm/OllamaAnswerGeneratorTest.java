package com.finflow.ai.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Wire test for the model call. It starts a plain JDK {@link HttpServer} and points the real Spring AI Ollama
 * adapter at it, then inspects the JSON request that actually left the process. Nothing here is a mock of the
 * adapter: a regression in the Spring AI options, in the request shape or in the model name is visible on the wire.
 */
class OllamaAnswerGeneratorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String MODEL = "llama3.2";
    private static final String SYSTEM = "Reply with a JSON object that names the transaction reference.";
    private static final String USER = "Operator question: Why did TXN-2026-0001 fail?";
    private static final String ANSWER = "{\"summary\":\"TXN-2026-0001 settled 2499.00 instead of 2500.00.\","
            + "\"possibleCauses\":[\"A gateway fee\"],\"recommendedActions\":[\"Compare the settlement report\"]}";

    private HttpServer server;
    private final AtomicReference<String> capturedBody = new AtomicReference<>();
    private final AtomicReference<String> capturedPath = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", this::handleChat);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsJsonModeNonStreamingRequestWithModelAndBothMessages() throws Exception {
        OllamaApi api = OllamaApi.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .build();
        OllamaChatOptions options = OllamaChatOptions.builder()
                .model(MODEL)
                .format("json")
                .temperature(0.1)
                .numPredict(512)
                .repeatPenalty(1.3)
                .build();
        OllamaChatModel chatModel = OllamaChatModel.builder()
                .ollamaApi(api)
                .defaultOptions(options)
                .build();
        AnswerGenerator generator = new OllamaAnswerGenerator(chatModel);

        String answer = generator.generate(SYSTEM, USER);

        assertEquals(ANSWER, answer, "the adapter must return the model content");

        String body = capturedBody.get();
        assertNotNull(body, "the adapter must send one request to the Ollama API");
        assertEquals("/api/chat", capturedPath.get(), "the chat call must use the Ollama chat endpoint");

        JsonNode request = MAPPER.readTree(body);
        assertEquals(MODEL, request.path("model").asText(), "the request must name the configured model");
        assertEquals("json", request.path("format").asText(), "the request must ask for JSON mode");
        assertFalse(request.path("stream").asBoolean(true), "the blocking call must not stream");
        assertEquals(512, request.path("options").path("num_predict").asInt(),
                "the output must be capped so a looping generation ends instead of hitting the timeout");
        assertEquals(1.3, request.path("options").path("repeat_penalty").asDouble(), 0.0001,
                "the repetition penalty must make a repeated phrase loop unlikely");

        JsonNode messages = request.path("messages");
        assertEquals(2, messages.size(), "a system message and a user message must be sent");
        assertEquals("system", messages.get(0).path("role").asText());
        assertEquals(SYSTEM, messages.get(0).path("content").asText());
        assertEquals("user", messages.get(1).path("role").asText());
        assertEquals(USER, messages.get(1).path("content").asText());
    }

    private void handleChat(HttpExchange exchange) throws IOException {
        capturedPath.set(exchange.getRequestURI().getPath());
        try (InputStream input = exchange.getRequestBody()) {
            capturedBody.set(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        String response = MAPPER.writeValueAsString(java.util.Map.of(
                "model", MODEL,
                "created_at", "2026-12-12T00:00:00Z",
                "message", java.util.Map.of("role", "assistant", "content", ANSWER),
                "done", true,
                "done_reason", "stop"));
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
