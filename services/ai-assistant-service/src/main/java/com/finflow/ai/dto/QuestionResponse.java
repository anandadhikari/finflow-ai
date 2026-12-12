package com.finflow.ai.dto;

import com.finflow.ai.facts.ExceptionInsights;

/**
 * Answer derived only from verified reconciliation aggregates. {@code generatedBy} is deterministic because no
 * model is allowed to invent portfolio numbers.
 */
public record QuestionResponse(
        String answer,
        String generatedBy,
        ExceptionInsights insights
) {
}
