package com.finflow.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.gateway.auth.AuthProperties;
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
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Refresh rotation and revocation against a real Redis. The refresh token is a signed token with
 * {@code token_use=refresh}; the gateway stores only revoked token ids.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT15M",
        "finflow.auth.refresh-ttl=PT8H",
        "finflow.gateway.rate-limit.enabled=false"
})
@AutoConfigureMockMvc
@Import(TokenRefreshAndRevocationIntegrationTest.Users.class)
class TokenRefreshAndRevocationIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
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

    @BeforeEach
    void clearRevocations() {
        template.execute((RedisCallback<Object>) connection -> {
            RedisConnection redis = (RedisConnection) connection;
            redis.serverCommands().flushDb();
            return null;
        });
    }

    @Test
    void issuesARefreshTokenAndRotatesItOnce() throws Exception {
        JsonNode first = login();
        assertEquals(900, first.path("expiresIn").asInt(), "access token lifetime is PT15M");
        String access = first.path("accessToken").asText();
        String refresh = first.path("refreshToken").asText();
        assertFalse(refresh.isBlank(), "login must return a refresh token");

        mockMvc.perform(get("/api/v1/anything").header("Authorization", "Bearer " + refresh))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/anything").header("Authorization", "Bearer " + access))
                .andExpect(status().isNotFound());

        MvcResult rotated = mockMvc.perform(refreshRequest(refresh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andReturn();
        JsonNode second = MAPPER.readTree(rotated.getResponse().getContentAsString());
        String nextAccess = second.path("accessToken").asText();
        String nextRefresh = second.path("refreshToken").asText();
        assertNotEquals(refresh, nextRefresh, "refresh must rotate the refresh token");
        assertNotEquals(access, nextAccess, "refresh must issue a new access token");

        mockMvc.perform(refreshRequest(refresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid or expired refresh token"));
        mockMvc.perform(get("/api/v1/anything").header("Authorization", "Bearer " + nextAccess))
                .andExpect(status().isNotFound());
        mockMvc.perform(refreshRequest(nextRefresh)).andExpect(status().isOk());
    }

    @Test
    void logoutRevokesTheAccessTokenAndTheRefreshToken() throws Exception {
        JsonNode tokens = login();
        String access = tokens.path("accessToken").asText();
        String refresh = tokens.path("refreshToken").asText();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshBody(refresh)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/anything").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(refreshRequest(refresh))
                .andExpect(status().isUnauthorized());

        // Logging out twice is harmless: the caller just wants to sign out.
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshBody(refresh)))
                .andExpect(status().isNoContent());
    }

    @Test
    void logoutWithOnlyARefreshTokenRevokesThatRefreshToken() throws Exception {
        JsonNode tokens = login();
        String refresh = tokens.path("refreshToken").asText();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshBody(refresh)))
                .andExpect(status().isNoContent());

        mockMvc.perform(refreshRequest(refresh)).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsAnUnknownOrEmptyRefreshToken() throws Exception {
        mockMvc.perform(refreshRequest("not-a-refresh-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid or expired refresh token"));
        mockMvc.perform(refreshRequest(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors").isNotEmpty());
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    private JsonNode login() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}"
                                .formatted(OPERATOR, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return MAPPER.readTree(result.getResponse().getContentAsString());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder refreshRequest(String token) {
        return post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content(refreshBody(token));
    }

    private static String refreshBody(String refreshToken) {
        return "{\"refreshToken\":\"%s\"}".formatted(refreshToken);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Users {

        @Bean
        @Primary
        AuthProperties authProperties() {
            return new AuthProperties(List.of(new AuthProperties.User(
                    OPERATOR, new BCryptPasswordEncoder().encode(PASSWORD), Set.of("OPERATOR"))), null);
        }
    }
}
