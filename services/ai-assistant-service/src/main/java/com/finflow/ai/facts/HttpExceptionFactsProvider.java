package com.finflow.ai.facts;

import com.finflow.ai.config.AiProperties;
import com.finflow.security.JwtIssuer;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/** Reads facts from the Reconciliation Service over REST; it never touches that service's database. */
@Component
public class HttpExceptionFactsProvider implements ExceptionFactsProvider {

    private static final String SERVICE_NAME = "ai-assistant-service";

    private final RestClient client;
    private final JwtIssuer jwtIssuer;

    public HttpExceptionFactsProvider(RestClient.Builder builder, AiProperties properties, JwtIssuer jwtIssuer) {
        this.client = builder.baseUrl(properties.reconciliationBaseUrl()).build();
        this.jwtIssuer = jwtIssuer;
    }

    @Override
    public ExceptionFacts fetch(UUID exceptionId) {
        try {
            ExceptionFacts facts = client.get()
                    .uri("/api/v1/reconciliation/exceptions/{id}", exceptionId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtIssuer.issueServiceToken(SERVICE_NAME))
                    .retrieve()
                    .body(ExceptionFacts.class);
            if (facts == null) {
                throw new ExceptionFactsUnavailableException("Reconciliation Service returned an empty body");
            }
            return facts;
        } catch (HttpClientErrorException.NotFound notFound) {
            throw new ExceptionFactsNotFoundException(exceptionId);
        } catch (RestClientException failure) {
            throw new ExceptionFactsUnavailableException(
                    "Could not load facts for exception %s: %s".formatted(exceptionId, failure.getMessage()));
        }
    }
}
