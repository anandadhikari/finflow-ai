package com.finflow.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A Prometheus scraper has no token, so {@code /actuator/prometheus} is permitted and must expose the common
 * {@code application} tag the shared observability module adds.
 */
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32",
        "finflow.gateway.rate-limit.enabled=false",
        "management.tracing.enabled=false"
})
@AutoConfigureMockMvc
@Import(TokenIssuanceIntegrationTest.Users.class)
class ActuatorEndpointIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void exposesPrometheusMetricsWithoutAToken() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("application=\"api-gateway\"")))
                .andExpect(content().string(containsString("jvm_memory_used_bytes")));
    }
}
