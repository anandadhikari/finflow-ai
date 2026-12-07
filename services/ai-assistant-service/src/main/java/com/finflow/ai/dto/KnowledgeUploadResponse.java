package com.finflow.ai.dto;

import java.time.Instant;
import java.util.UUID;

public record KnowledgeUploadResponse(
        UUID documentId,
        String documentName,
        String documentType,
        int chunks,
        int characters,
        Instant createdAt
) {
}
