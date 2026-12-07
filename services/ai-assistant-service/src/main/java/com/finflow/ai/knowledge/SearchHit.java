package com.finflow.ai.knowledge;

import java.util.UUID;

/** One retrieved chunk with the document it came from and its cosine similarity to the query. */
public record SearchHit(
        UUID chunkId,
        String documentName,
        String documentType,
        String chunkContent,
        double similarity
) {
}
