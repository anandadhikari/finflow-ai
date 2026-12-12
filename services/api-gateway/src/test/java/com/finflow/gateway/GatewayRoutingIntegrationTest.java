package com.finflow.gateway;

import com.finflow.security.FinflowRoles;
import com.finflow.security.JwtIssuer;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the routing half of the gateway against a stub backend: paths, an authenticated GET, a JSON POST
 * body with its headers, and a multipart settlement upload. An unauthenticated request is stopped before it
 * reaches the backend.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        // Routing needs no Redis, and the limiter has its own tests.
        "finflow.gateway.rate-limit.enabled=false"
})
class GatewayRoutingIntegrationTest {

    private static final AtomicReference<String> SEEN_PATH = new AtomicReference<>();
    private static final AtomicReference<String> SEEN_AUTHORIZATION = new AtomicReference<>();
    private static final AtomicReference<String> SEEN_CORRELATION_ID = new AtomicReference<>();
    private static final AtomicReference<String> SEEN_CONTENT_TYPE = new AtomicReference<>();
    private static final AtomicReference<String> SEEN_IDEMPOTENCY_KEY = new AtomicReference<>();
    private static final AtomicReference<String> SEEN_JSON_BODY = new AtomicReference<>();
    private static final AtomicReference<String> SEEN_MULTIPART_BODY = new AtomicReference<>();
    private static final AtomicReference<String> SEEN_PROJECTION_PATH = new AtomicReference<>();
    private static final AtomicReference<String> SEEN_PAYMENT_ADMIN_PATH = new AtomicReference<>();
    private static final HttpServer BACKEND = startBackend();
    private static final HttpServer PROJECTION_BACKEND = startProjectionBackend();

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JwtIssuer jwtIssuer;

    @DynamicPropertySource
    static void routeToStubBackend(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].id", () -> "test-transaction");
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].predicates[0]",
                () -> "Path=/api/v1/transactions/**");
        registry.add("spring.cloud.gateway.server.webmvc.routes[1].id", () -> "test-settlement");
        registry.add("spring.cloud.gateway.server.webmvc.routes[1].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[1].predicates[0]",
                () -> "Path=/api/v1/settlements/**");
        // Routes 2 to 5 in application.yml, in order: the projection route and the two service-owned DLT
        // replay routes must win over the generic payment admin route for their paths.
        registry.add("spring.cloud.gateway.server.webmvc.routes[2].id", () -> "test-projection-admin");
        registry.add("spring.cloud.gateway.server.webmvc.routes[2].uri",
                () -> "http://127.0.0.1:" + PROJECTION_BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[2].predicates[0]",
                () -> "Path=/api/v1/admin/projection/**");
        // Indices 3 to 5 are the service-owned DLT routes; the test overrides them too so the bound
        // route list has no gaps between the overridden entries.
        registry.add("spring.cloud.gateway.server.webmvc.routes[3].id", () -> "test-transaction-dlt");
        registry.add("spring.cloud.gateway.server.webmvc.routes[3].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[3].predicates[0]",
                () -> "Path=/api/v1/admin/dlt/payment-events/**");
        registry.add("spring.cloud.gateway.server.webmvc.routes[4].id", () -> "test-reconciliation-dlt");
        registry.add("spring.cloud.gateway.server.webmvc.routes[4].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[4].predicates[0]",
                () -> "Path=/api/v1/admin/dlt/transaction-events/**");
        registry.add("spring.cloud.gateway.server.webmvc.routes[5].id", () -> "test-notification-dlt");
        registry.add("spring.cloud.gateway.server.webmvc.routes[5].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[5].predicates[0]",
                () -> "Path=/api/v1/admin/dlt/reconciliation-events/**");
        // Indices 6 to 8 are the per-service outbox requeue routes; index 9 is the generic admin route.
        registry.add("spring.cloud.gateway.server.webmvc.routes[6].id", () -> "test-transaction-outbox");
        registry.add("spring.cloud.gateway.server.webmvc.routes[6].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[6].predicates[0]",
                () -> "Path=/api/v1/admin/outbox/transactions/**");
        registry.add("spring.cloud.gateway.server.webmvc.routes[7].id", () -> "test-reconciliation-outbox");
        registry.add("spring.cloud.gateway.server.webmvc.routes[7].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[7].predicates[0]",
                () -> "Path=/api/v1/admin/outbox/reconciliation/**");
        registry.add("spring.cloud.gateway.server.webmvc.routes[8].id", () -> "test-payment-outbox");
        registry.add("spring.cloud.gateway.server.webmvc.routes[8].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[8].predicates[0]",
                () -> "Path=/api/v1/admin/outbox/payments/**");
        registry.add("spring.cloud.gateway.server.webmvc.routes[9].id", () -> "test-payment-admin");
        registry.add("spring.cloud.gateway.server.webmvc.routes[9].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[9].predicates[0]",
                () -> "Path=/api/v1/admin/**");
    }

    @Test
    void routesTheProjectionRebuildAheadOfTheGenericAdminRoute() {
        String token = jwtIssuer.issue("ops.admin", Set.of(FinflowRoles.ADMIN.name()));
        SEEN_PROJECTION_PATH.set(null);
        SEEN_PAYMENT_ADMIN_PATH.set(null);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        ResponseEntity<String> rebuild = rest.exchange("/api/v1/admin/projection/rebuild",
                HttpMethod.POST, new HttpEntity<>(headers), String.class);

        assertEquals(HttpStatus.OK, rebuild.getStatusCode());
        assertTrue(rebuild.getBody().contains("PROJECTION"));
        assertEquals("/api/v1/admin/projection/rebuild", SEEN_PROJECTION_PATH.get());
        assertNull(SEEN_PAYMENT_ADMIN_PATH.get(), "the generic admin route must not claim this path");

        ResponseEntity<String> replay = rest.exchange("/api/v1/admin/dlt/replay",
                HttpMethod.POST, new HttpEntity<>(headers), String.class);

        assertEquals(HttpStatus.OK, replay.getStatusCode());
        assertTrue(replay.getBody().contains("PAYMENT"));
        assertEquals("/api/v1/admin/dlt/replay", SEEN_PAYMENT_ADMIN_PATH.get());
    }

    @Test
    void routesEachOutboxRequeuePathToTheOwningService() {
        String token = jwtIssuer.issue("ops.admin", Set.of(FinflowRoles.ADMIN.name()));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"eventIds\":[\"00000000-0000-4000-8000-000000000001\"]}";

        for (String service : java.util.List.of("transactions", "payments", "reconciliation")) {
            SEEN_PAYMENT_ADMIN_PATH.set(null);
            ResponseEntity<String> response = rest.exchange("/api/v1/admin/outbox/" + service + "/requeue",
                    HttpMethod.POST, new HttpEntity<>(body, headers), String.class);

            assertEquals(HttpStatus.OK, response.getStatusCode());
            assertEquals("/api/v1/admin/outbox/" + service + "/requeue", SEEN_PAYMENT_ADMIN_PATH.get());
        }
    }

    @Test
    void proxiesAnAuthenticatedRequestAndForwardsIdentityAndCorrelationId() {
        String token = jwtIssuer.issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));
        SEEN_PATH.set(null);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.set("X-Correlation-Id", "corr-from-client");

        ResponseEntity<String> response = rest.exchange("/api/v1/transactions/abc",
                HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody().contains("PROXIED"));
        assertEquals("/api/v1/transactions/abc", SEEN_PATH.get());
        assertEquals("Bearer " + token, SEEN_AUTHORIZATION.get());
        assertEquals("corr-from-client", SEEN_CORRELATION_ID.get());
        assertEquals("corr-from-client", response.getHeaders().getFirst("X-Correlation-Id"));
    }

    @Test
    void generatesACorrelationIdWhenTheCallerSendsNone() {
        String token = jwtIssuer.issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        ResponseEntity<String> response = rest.exchange("/api/v1/transactions/def",
                HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        String forwarded = SEEN_CORRELATION_ID.get();
        assertNotNull(forwarded);
        assertEquals(forwarded, response.getHeaders().getFirst("X-Correlation-Id"));
    }

    @Test
    void forwardsAJsonPostBodyAndItsHeadersIntact() {
        String token = jwtIssuer.issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));
        SEEN_JSON_BODY.set(null);
        SEEN_CONTENT_TYPE.set(null);
        SEEN_IDEMPOTENCY_KEY.set(null);

        String body = "{\"customerId\":\"c0c0c0c0-0000-4000-8000-000000000001\","
                + "\"amount\":2500.00,\"currency\":\"INR\",\"paymentMethod\":\"UPI\"}";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", "idem-json-001");

        ResponseEntity<String> response = rest.exchange("/api/v1/transactions",
                HttpMethod.POST, new HttpEntity<>(body, headers), String.class);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals(body, SEEN_JSON_BODY.get(), "the JSON body must arrive byte-for-byte");
        assertTrue(SEEN_CONTENT_TYPE.get().startsWith("application/json"));
        assertEquals("idem-json-001", SEEN_IDEMPOTENCY_KEY.get());
        assertEquals("/api/v1/transactions", SEEN_PATH.get());
    }

    @Test
    void forwardsAMultipartSettlementUploadIntact() {
        String token = jwtIssuer.issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));
        SEEN_MULTIPART_BODY.set(null);
        SEEN_CONTENT_TYPE.set(null);

        String csv = "external_reference,transaction_reference,amount,currency\n"
                + "SET-1,TXN-1,2500.00,INR\n";
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(csv.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "settlement.csv";
            }
        });
        form.add("source", "GATEWAY_CSV");
        form.add("businessDate", "2026-12-07");

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<String> response = rest.postForEntity("/api/v1/settlements/upload",
                new HttpEntity<>(form, headers), String.class);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertNotNull(SEEN_MULTIPART_BODY.get(), "the backend must receive a body");
        assertTrue(SEEN_CONTENT_TYPE.get().startsWith("multipart/form-data"));
        assertTrue(SEEN_MULTIPART_BODY.get().contains("filename=\"settlement.csv\""),
                "the file part and its filename must survive");
        assertTrue(SEEN_MULTIPART_BODY.get().contains("SET-1,TXN-1,2500.00,INR"),
                "the file content must arrive unchanged");
        assertTrue(SEEN_MULTIPART_BODY.get().contains("name=\"source\""));
        assertTrue(SEEN_MULTIPART_BODY.get().contains("GATEWAY_CSV"));
        assertTrue(SEEN_MULTIPART_BODY.get().contains("name=\"businessDate\""));
        assertTrue(SEEN_MULTIPART_BODY.get().contains("2026-12-07"));
        assertEquals("/api/v1/settlements/upload", SEEN_PATH.get());
    }

    @Test
    void rejectsAnUnauthenticatedRequestBeforeItReachesTheBackend() {
        SEEN_PATH.set(null);

        ResponseEntity<String> response = rest.getForEntity("/api/v1/transactions/abc", String.class);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertNull(SEEN_PATH.get());
    }

    private static HttpServer startBackend() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/transactions", exchange -> {
                SEEN_PATH.set(exchange.getRequestURI().getPath());
                SEEN_AUTHORIZATION.set(exchange.getRequestHeaders().getFirst("Authorization"));
                SEEN_CORRELATION_ID.set(exchange.getRequestHeaders().getFirst("X-Correlation-Id"));
                SEEN_CONTENT_TYPE.set(exchange.getRequestHeaders().getFirst("Content-Type"));
                if ("POST".equals(exchange.getRequestMethod())) {
                    SEEN_IDEMPOTENCY_KEY.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
                    SEEN_JSON_BODY.set(new String(exchange.getRequestBody().readAllBytes(),
                            StandardCharsets.UTF_8));
                }
                respond(exchange, "POST".equals(exchange.getRequestMethod()) ? 201 : 200,
                        "{\"status\":\"PROXIED\"}");
            });
            server.createContext("/api/v1/admin", exchange -> {
                SEEN_PAYMENT_ADMIN_PATH.set(exchange.getRequestURI().getPath());
                respond(exchange, 200, "{\"status\":\"PAYMENT\"}");
            });
            server.createContext("/api/v1/settlements/upload", exchange -> {
                SEEN_PATH.set(exchange.getRequestURI().getPath());
                SEEN_CONTENT_TYPE.set(exchange.getRequestHeaders().getFirst("Content-Type"));
                SEEN_MULTIPART_BODY.set(new String(exchange.getRequestBody().readAllBytes(),
                        StandardCharsets.UTF_8));
                respond(exchange, 201, "{\"id\":\"batch-from-stub\"}");
            });
            server.start();
            return server;
        } catch (IOException failure) {
            throw new IllegalStateException("Could not start the stub backend", failure);
        }
    }

    private static HttpServer startProjectionBackend() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/admin/projection", exchange -> {
                SEEN_PROJECTION_PATH.set(exchange.getRequestURI().getPath());
                respond(exchange, 200, "{\"status\":\"PROJECTION\"}");
            });
            server.start();
            return server;
        } catch (IOException failure) {
            throw new IllegalStateException("Could not start the projection stub backend", failure);
        }
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    @AfterAll
    static void stopBackend() {
        BACKEND.stop(0);
        PROJECTION_BACKEND.stop(0);
    }
}
