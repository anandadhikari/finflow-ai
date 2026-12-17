package com.finflow.gateway;

import com.finflow.gateway.auth.AuthProperties;
import com.finflow.gateway.ratelimit.RedisRequestCounter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The gateway rate limit against a real Redis: the window is counted in Redis, so this is the only way to
 * check that the third request inside one minute is rejected and that health endpoints stay unlimited.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        "finflow.gateway.rate-limit.requests-per-minute=2"
})
@AutoConfigureMockMvc
@Import(RateLimitIntegrationTest.Users.class)
class RateLimitIntegrationTest {

    private static final String OPERATOR = "ops.alice";
    private static final String PASSWORD = "correct-horse-battery-staple";

    @Container
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StringRedisTemplate template;

    @Autowired
    private RedisRequestCounter counter;

    @BeforeEach
    void clearTheWindow() {
        template.execute((RedisCallback<Object>) connection -> {
            RedisConnection redis = (RedisConnection) connection;
            redis.serverCommands().flushDb();
            return null;
        });
    }

    @Test
    void rejectsRequestsOverTheLimitWithTheSharedErrorShape() throws Exception {
        mockMvc.perform(login()).andExpect(status().isOk());
        mockMvc.perform(login()).andExpect(status().isOk());

        mockMvc.perform(login())
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"))
                .andExpect(jsonPath("$.message").value("Rate limit exceeded; retry after 60 seconds"))
                .andExpect(jsonPath("$.path").value("/api/v1/auth/token"));
    }

    @Test
    void countsTheWindowInRedisWithAnExpiry() {
        counter.increment("finflow:test:window", java.time.Duration.ofMinutes(1));
        counter.increment("finflow:test:window", java.time.Duration.ofMinutes(1));

        Set<String> keys = template.keys("finflow:test:window");
        assertEquals(Boolean.TRUE, keys != null && keys.contains("finflow:test:window"), "the counter is stored");
        Long ttl = template.getExpire("finflow:test:window");
        assertTrue(ttl != null && ttl > 0, "the counter must expire, otherwise a caller is locked out forever");
    }

    @Test
    void doesNotCountCorsPreflightRequestsAgainstTheLimit() throws Exception {
        for (int request = 0; request < 3; request++) {
            mockMvc.perform(options("/api/v1/transactions")
                            .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                            "http://localhost:5173"));
        }

        mockMvc.perform(login()).andExpect(status().isOk());
        mockMvc.perform(login()).andExpect(status().isOk());
        mockMvc.perform(login()).andExpect(status().isTooManyRequests());
    }

    @Test
    void leavesHealthAndDocumentationUnlimited() throws Exception {
        for (int request = 0; request < 5; request++) {
            mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        }
        mockMvc.perform(get("/actuator/info")).andExpect(status().isOk());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder login() {
        return post("/api/v1/auth/token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(OPERATOR, PASSWORD));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Users {

        @Bean
        @Primary
        AuthProperties authProperties() {
            return new AuthProperties(java.util.List.of(new AuthProperties.User(
                    OPERATOR, new BCryptPasswordEncoder().encode(PASSWORD), Set.of("OPERATOR"))), null);
        }
    }
}
