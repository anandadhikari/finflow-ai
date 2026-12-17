package com.finflow.gateway;

import com.finflow.gateway.auth.AuthProperties;
import com.finflow.security.FinflowRoles;
import com.finflow.security.JwtIssuer;
import com.finflow.security.SecurityProperties;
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
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        // Token issuance has its own tests; the rate limit is covered by RateLimitIntegrationTest.
        "finflow.gateway.rate-limit.enabled=false"
})
@AutoConfigureMockMvc
@Import(TokenIssuanceIntegrationTest.Users.class)
class TokenIssuanceIntegrationTest {

    static final String OPERATOR = "ops.alice";
    static final String OPERATOR_PASSWORD = "correct-horse-battery-staple";
    static final String ADMIN = "admin.bob";
    static final String ADMIN_PASSWORD = "another-long-dev-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private SecurityProperties securityProperties;

    @Test
    void issuesATokenThatCarriesTheUsersRoles() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(OPERATOR, OPERATOR_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andReturn();

        String token = result.getResponse().getContentAsString()
                .replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
        Jwt jwt = jwtDecoder.decode(token);

        assertEquals(OPERATOR, jwt.getSubject());
        assertEquals("finflow-test", jwt.getClaimAsString("iss"));
        assertEquals(List.of(FinflowRoles.OPERATOR.name()), jwt.getClaimAsStringList("roles"));
    }

    @Test
    void givesDifferentRolesToDifferentUsers() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(ADMIN, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        String token = result.getResponse().getContentAsString()
                .replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");

        assertEquals(List.of(FinflowRoles.ADMIN.name()), jwtDecoder.decode(token).getClaimAsStringList("roles"));
    }

    @Test
    void rejectsAWrongPasswordAndAnUnknownUserWithTheSameAnswer() throws Exception {
        mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(OPERATOR, "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid username or password"));

        mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials("nobody", "whatever-long-enough")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid username or password"));
    }

    @Test
    void rejectsAnEmptyRequest() throws Exception {
        mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials("", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors").isNotEmpty());
    }

    @Test
    void requiresABearerTokenForOtherEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/anything"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void acceptsATokenOnOtherEndpoints() throws Exception {
        String token = new JwtIssuer(securityProperties, Clock.systemUTC())
                .issue(OPERATOR, Set.of(FinflowRoles.OPERATOR.name()));

        // No such route exists yet, so an authenticated request is a 404 rather than a 401.
        mockMvc.perform(get("/api/v1/anything").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void refusesAnUnknownRoleWhenLoadingUsers() {
        assertThrows(IllegalArgumentException.class, () -> new AuthProperties(List.of(
                new AuthProperties.User("bad.user", "{bcrypt}", Set.of("SUPERUSER"))), null));
    }

    private static String credentials(String username, String password) {
        return "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Users {

        private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

        @Bean
        @Primary
        AuthProperties authProperties() {
            return new AuthProperties(List.of(
                    new AuthProperties.User(OPERATOR, ENCODER.encode(OPERATOR_PASSWORD), Set.of("OPERATOR")),
                    new AuthProperties.User(ADMIN, ENCODER.encode(ADMIN_PASSWORD), Set.of("ADMIN"))), null);
        }
    }
}
