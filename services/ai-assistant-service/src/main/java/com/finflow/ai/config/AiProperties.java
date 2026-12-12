package com.finflow.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @param chatModel           model name recorded on every investigation
 * @param embeddingDimensions must match the vector column; a different model needs a migration
 * @param chatTimeout         hard budget for one model call, after which the deterministic fallback is used
 * @param retrievalTimeout    hard budget for the embedding + vector search step
 * @param cacheTtl            how long an identical, non-degraded investigation may be reused
 */
@ConfigurationProperties("finflow.ai")
public record AiProperties(
        String chatModel,
        String embeddingModel,
        int embeddingDimensions,
        Duration chatTimeout,
        Duration retrievalTimeout,
        Duration cacheTtl,
        int defaultTopK,
        int maxChunks,
        String reconciliationBaseUrl
) {
}
