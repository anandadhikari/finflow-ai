package com.finflow.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A portfolio-level operator question. */
public record QuestionRequest(
        @NotBlank @Size(max = 500) String question,
        Integer days
) {
}
