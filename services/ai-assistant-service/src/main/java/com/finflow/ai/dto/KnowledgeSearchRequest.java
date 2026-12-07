package com.finflow.ai.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KnowledgeSearchRequest(

        @NotBlank(message = "query is required")
        @Size(max = 500, message = "query must be at most 500 characters")
        String query,

        @Min(1) @Max(20)
        Integer topK,

        @Size(max = 50)
        String documentType
) {
}
