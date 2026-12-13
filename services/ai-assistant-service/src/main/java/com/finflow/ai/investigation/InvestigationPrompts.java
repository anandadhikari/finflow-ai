package com.finflow.ai.investigation;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Versioned prompt template ({@code prompts/investigation-v3.st}). The template lives in resources so changing
 * the wording is a reviewable change, not a code edit inside a string literal. Earlier versions stay in the same
 * folder so the evaluation corpus can name the exact template it targets.
 */
@Component
public class InvestigationPrompts {

    private static final String TEMPLATE_PATH = "prompts/investigation-v3.st";
    private static final String TEMPLATE = load();

    public String systemPrompt(String factsBlock, String contextBlock) {
        return TEMPLATE
                .replace("{{facts}}", factsBlock)
                .replace("{{context}}", contextBlock);
    }

    public String userPrompt(String question) {
        return "Operator question: " + question.strip();
    }

    private static String load() {
        try {
            return new ClassPathResource(TEMPLATE_PATH).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("Prompt template %s is missing".formatted(TEMPLATE_PATH), failure);
        }
    }
}
