package com.finflow.ai.facts;

import com.finflow.ai.config.AiProperties;
import com.finflow.security.JwtIssuer;
import com.finflow.security.SecurityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HttpExceptionFactsProviderTest {

    private static final String BASE_URL = "http://reconciliation.test";

    private static final String SECRET = "finflow-test-secret-that-is-long-enough-32";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final HttpExceptionFactsProvider provider = new HttpExceptionFactsProvider(
            builder, properties(), jwtIssuer());

    @Test
    void mapsTheExceptionResponseToFacts() {
        UUID exceptionId = UUID.randomUUID();
        server.expect(requestTo(BASE_URL + "/api/v1/reconciliation/exceptions/" + exceptionId))
                .andExpect(header(HttpHeaders.AUTHORIZATION, startsWith("Bearer ")))
                .andRespond(withSuccess("""
                        {"id":"%s","batchId":"11111111-2222-3333-4444-555555555555",
                         "transactionReference":"TXN-ABCD1234","matchStatus":"AMOUNT_MISMATCH",
                         "expectedAmount":2500.00,"actualAmount":2499.00,"mismatchReason":"Amount differs",
                         "severity":"HIGH","category":"AMOUNT_MISMATCH","status":"OPEN",
                         "createdAt":"2026-12-06T10:00:00Z"}
                        """.formatted(exceptionId), MediaType.APPLICATION_JSON));

        ExceptionFacts facts = provider.fetch(exceptionId);

        assertEquals(exceptionId, facts.id());
        assertEquals("TXN-ABCD1234", facts.transactionReference());
        assertEquals("AMOUNT_MISMATCH", facts.matchStatus());
        assertEquals(new BigDecimal("2500.00"), facts.expectedAmount());
        assertEquals("HIGH", facts.severity());
        assertEquals(Instant.parse("2026-12-06T10:00:00Z"), facts.createdAt());
    }

    @Test
    void turns404IntoANotFoundError() {
        UUID exceptionId = UUID.randomUUID();
        server.expect(requestTo(BASE_URL + "/api/v1/reconciliation/exceptions/" + exceptionId))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThrows(ExceptionFactsNotFoundException.class, () -> provider.fetch(exceptionId));
    }

    @Test
    void turnsOtherFailuresIntoAnUnavailableError() {
        UUID exceptionId = UUID.randomUUID();
        server.expect(requestTo(BASE_URL + "/api/v1/reconciliation/exceptions/" + exceptionId))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThrows(ExceptionFactsUnavailableException.class, () -> provider.fetch(exceptionId));
    }

    private static AiProperties properties() {
        return new AiProperties("llama3.2", "nomic-embed-text", 768,
                Duration.ofSeconds(20), Duration.ofSeconds(10), Duration.ofMinutes(10), 4, 400, BASE_URL);
    }

    private static JwtIssuer jwtIssuer() {
        return new JwtIssuer(new SecurityProperties("finflow-test", Duration.ofHours(1), SECRET),
                java.time.Clock.systemUTC());
    }
}
