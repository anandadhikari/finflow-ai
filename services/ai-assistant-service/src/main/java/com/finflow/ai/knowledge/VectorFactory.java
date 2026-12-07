package com.finflow.ai.knowledge;

import com.finflow.ai.config.AiProperties;
import com.finflow.ai.exception.AiUnavailableException;
import com.finflow.ai.llm.TextEmbedder;
import org.springframework.stereotype.Component;

/**
 * Turns text into a pgvector literal, guarding the one invariant the database cannot check: the vector must have
 * exactly the dimensions of the {@code vector} column.
 */
@Component
public class VectorFactory {

    private final TextEmbedder embedder;
    private final AiProperties properties;

    public VectorFactory(TextEmbedder embedder, AiProperties properties) {
        this.embedder = embedder;
        this.properties = properties;
    }

    public String literal(String text) {
        float[] vector;
        try {
            vector = embedder.embed(text);
        } catch (RuntimeException failure) {
            throw new AiUnavailableException("The embedding model is unavailable", failure);
        }
        if (vector == null || vector.length != properties.embeddingDimensions()) {
            throw new AiUnavailableException(
                    "The embedding model returned %s dimensions but the knowledge base stores %d"
                            .formatted(vector == null ? "no" : vector.length, properties.embeddingDimensions()));
        }
        return Vectors.toLiteral(vector);
    }
}
