package com.finflow.ai.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Answer to one operator question.
 *
 * <p>{@code category} and the facts behind it are produced by Java; {@code summary}, {@code possibleCauses} and
 * {@code recommendedActions} come from the model and are labelled as hypotheses. {@code sources} is filled by
 * Java from the retrieval step, never by the model. {@code degraded} is true when the model was unavailable or
 * its answer could not be validated, in which case the text is a deterministic fallback.
 */
public record InvestigationResponse(
        UUID investigationId,
        UUID exceptionId,
        String category,
        String summary,
        List<String> possibleCauses,
        List<String> recommendedActions,
        List<String> sources,
        boolean degraded,
        boolean cached,
        String modelName,
        Instant createdAt
) {
}
