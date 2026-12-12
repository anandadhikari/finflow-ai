package com.finflow.ai.facts;

import com.finflow.ai.config.AiProperties;
import com.finflow.security.JwtIssuer;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Reads verified aggregate exception facts from the Reconciliation Service over REST. */
@Component
public class HttpExceptionInsightsProvider implements ExceptionInsightsProvider {

    private static final String SERVICE_NAME = "ai-assistant-service";

    private final RestClient client;
    private final JwtIssuer jwtIssuer;

    public HttpExceptionInsightsProvider(RestClient.Builder builder,
                                         AiProperties properties,
                                         JwtIssuer jwtIssuer) {
        this.client = builder.baseUrl(properties.reconciliationBaseUrl()).build();
        this.jwtIssuer = jwtIssuer;
    }

    @Override
    public ExceptionInsights fetch(int days) {
        try {
            ExceptionInsights insights = client.get()
                    .uri("/api/v1/reconciliation/exceptions/insights?days={days}", days)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtIssuer.issueServiceToken(SERVICE_NAME))
                    .retrieve()
                    .body(ExceptionInsights.class);
            if (insights == null) {
                throw new ExceptionFactsUnavailableException("Reconciliation Service returned an empty insights body");
            }
            return insights;
        } catch (RestClientException failure) {
            throw new ExceptionFactsUnavailableException(
                    "Could not load exception insights: " + failure.getMessage());
        }
    }
}
