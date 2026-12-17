package com.finflow.gateway;

import com.finflow.gateway.auth.AuthProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Redis is a protective dependency, not a requirement for authentication: when it cannot be reached the
 * gateway logs it and serves the request instead of failing the caller. The limit here is one request per
 * minute, so a second successful login proves the counter was not consulted.
 */
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        "spring.data.redis.port=1",
        "spring.data.redis.connect-timeout=200ms",
        "spring.data.redis.timeout=300ms",
        "finflow.gateway.rate-limit.requests-per-minute=1"
})
@AutoConfigureMockMvc
@Import(RateLimitUnavailableIntegrationTest.Users.class)
class RateLimitUnavailableIntegrationTest {

    private static final String OPERATOR = "ops.alice";
    private static final String PASSWORD = "correct-horse-battery-staple";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void servesRequestsWhenRedisIsUnreachable() throws Exception {
        mockMvc.perform(login()).andExpect(status().isOk());
        mockMvc.perform(login()).andExpect(status().isOk());
    }

    @Test
    void loginWorksButRefreshAndLogoutFailClosedWhenRedisIsUnreachable() throws Exception {
        MvcResult login = mockMvc.perform(login()).andExpect(status().isOk()).andReturn();
        String body = login.getResponse().getContentAsString();
        String refresh = body.replaceAll(".*\"refreshToken\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(refresh)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.message").value("Revocation store is unavailable; retry later"));
        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(refresh)))
                .andExpect(status().isServiceUnavailable());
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
            return new AuthProperties(List.of(new AuthProperties.User(
                    OPERATOR, new BCryptPasswordEncoder().encode(PASSWORD), Set.of("OPERATOR"))), null);
        }
    }
}
