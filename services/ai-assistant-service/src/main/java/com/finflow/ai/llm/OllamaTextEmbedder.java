package com.finflow.ai.llm;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

/** Spring AI adapter for the local Ollama embedding model. */
@Component
public class OllamaTextEmbedder implements TextEmbedder {

    private final EmbeddingModel embeddingModel;

    public OllamaTextEmbedder(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    @Override
    public float[] embed(String text) {
        return embeddingModel.embed(text);
    }
}
