package com.finflow.ai.llm;

/** Port for turning text into a vector. */
public interface TextEmbedder {

    float[] embed(String text);
}
