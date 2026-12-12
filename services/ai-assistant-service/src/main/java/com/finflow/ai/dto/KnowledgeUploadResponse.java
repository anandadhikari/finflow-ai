package com.finflow.ai.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record KnowledgeUploadResponse(
        UUID documentId,
        String documentName,
        String documentType,
        List<String> allowedRoles,
        int chunks,
        int characters,
        Instant createdAt
) {
}
