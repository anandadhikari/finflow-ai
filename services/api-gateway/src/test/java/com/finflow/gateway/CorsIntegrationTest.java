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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CORS behaviour at the gateway for the frontend dev origin: a preflight needs no token, an actual request
 * carries the origin and exposes the headers the UI reads, and an unknown origin is refused.
 */
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        "finflow.gateway.rate-limit.enabled=false"
})
@AutoConfigureMockMvc
@Import(CorsIntegrationTest.Users.class)
class CorsIntegrationTest {

    private static final String DEV_ORIGIN = "http://localhost:5173";
    private static final String OPERATOR = "ops.alice";
    private static final String PASSWORD = "correct-horse-battery-staple";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void allowsAPreflightFromTheFrontendDevOriginWithoutAToken() throws Exception {
        mockMvc.perform(options("/api/v1/transactions")
                        .header(HttpHeaders.ORIGIN, DEV_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS,
                                "authorization,content-type,idempotency-key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, DEV_ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("POST")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("PATCH")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        containsString("authorization")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        containsString("idempotency-key")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        containsString("X-Correlation-Id")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        containsString("Retry-After")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_MAX_AGE, "3600"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
    }

    @Test
    void putsTheCorsHeadersOnAnActualRequestFromTheFrontendOrigin() throws Exception {
        mockMvc.perform(post("/api/v1/auth/token")
                        .header(HttpHeaders.ORIGIN, DEV_ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(OPERATOR, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, DEV_ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        containsString("X-Correlation-Id")));
    }

    @Test
    void rejectsAPreflightFromAnUnknownOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/transactions")
                        .header(HttpHeaders.ORIGIN, "http://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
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
