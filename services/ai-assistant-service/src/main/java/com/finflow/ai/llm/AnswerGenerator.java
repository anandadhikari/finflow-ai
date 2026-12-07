package com.finflow.ai.llm;

/**
 * Port for the chat model. Keeping it this narrow means the investigation pipeline does not depend on Spring AI
 * types and can be tested with a deterministic fake (no model server needed).
 */
public interface AnswerGenerator {

    /** @return the model's raw answer, expected to be JSON but never trusted until it is parsed */
    String generate(String systemPrompt, String userPrompt);
}
