package com.finflow.gateway;

import com.finflow.security.FinflowRoles;
import com.finflow.security.JwtIssuer;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the Redis rate limit sits on the routed request path: the third request inside the window is rejected
 * by the gateway and never reaches the service.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        "finflow.gateway.rate-limit.requests-per-minute=2"
})
class GatewayRoutedRateLimitIntegrationTest {

    private static final AtomicInteger BACKEND_HITS = new AtomicInteger();
    private static final HttpServer BACKEND = startBackend();

    @Container
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].id", () -> "test-transaction");
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].uri",
                () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].predicates[0]",
                () -> "Path=/api/v1/transactions/**");
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JwtIssuer jwtIssuer;

    @Autowired
    private StringRedisTemplate template;

    @BeforeEach
    void clearTheWindow() {
        BACKEND_HITS.set(0);
        template.execute((RedisCallback<Object>) connection -> {
            RedisConnection redis = (RedisConnection) connection;
            redis.serverCommands().flushDb();
            return null;
        });
    }

    @Test
    void rejectsTheThirdRoutedRequestBeforeItReachesTheBackend() {
        String token = jwtIssuer.issue("ops.alice", Set.of(FinflowRoles.OPERATOR.name()));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        for (int request = 0; request < 2; request++) {
            ResponseEntity<String> allowed = rest.exchange("/api/v1/transactions/abc",
                    HttpMethod.GET, new HttpEntity<>(headers), String.class);
            assertEquals(HttpStatus.OK, allowed.getStatusCode());
        }

        ResponseEntity<String> rejected = rest.exchange("/api/v1/transactions/abc",
                HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, rejected.getStatusCode());
        assertEquals("60", rejected.getHeaders().getFirst("Retry-After"));
        assertTrue(rejected.getBody().contains("/api/v1/transactions/abc"));
        assertEquals(2, BACKEND_HITS.get(), "the rejected request must not reach the service");
    }

    private static HttpServer startBackend() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/transactions", exchange -> {
                BACKEND_HITS.incrementAndGet();
                byte[] body = "{\"status\":\"PROXIED\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException failure) {
            throw new IllegalStateException("Could not start the stub backend", failure);
        }
    }
}
