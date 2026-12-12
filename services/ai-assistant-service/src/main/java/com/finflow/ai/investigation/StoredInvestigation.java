package com.finflow.ai.investigation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One row of the AI audit log: what was asked, what facts were used, what was retrieved and what was answered. */
public record StoredInvestigation(
        UUID id,
        UUID exceptionId,
        String question,
        String questionHash,
        String category,
        String summary,
        List<String> possibleCauses,
        List<String> recommendedActions,
        List<String> sources,
        List<String> contextLines,
        String factsJson,
        String modelName,
        boolean degraded,
        boolean cached,
        Instant createdAt
) {
}
