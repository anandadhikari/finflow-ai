package com.finflow.ai.knowledge;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a document into overlapping word windows so a chunk boundary cannot hide a sentence an operator needs.
 * Deterministic: the same text always produces the same chunks, which keeps the knowledge base reproducible.
 */
@Component
public class TextChunker {

    static final int WORDS_PER_CHUNK = 120;
    static final int OVERLAP_WORDS = 20;

    /** @throws InvalidKnowledgeDocumentException when the text is empty or needs more chunks than allowed */
    public List<String> chunk(String text, int maxChunks) {
        String normalized = text == null ? "" : text.strip();
        if (normalized.isEmpty()) {
            throw new InvalidKnowledgeDocumentException(List.of("The document has no text"));
        }
        String[] words = normalized.split("\\s+");
        if (words.length <= WORDS_PER_CHUNK) {
            return List.of(String.join(" ", words));
        }

        int step = WORDS_PER_CHUNK - OVERLAP_WORDS;
        int needed = 1 + (int) Math.ceil((words.length - WORDS_PER_CHUNK) / (double) step);
        if (needed > maxChunks) {
            throw new InvalidKnowledgeDocumentException(List.of(
                    "The document needs %d chunks, more than the limit of %d".formatted(needed, maxChunks)));
        }

        List<String> chunks = new ArrayList<>(needed);
        for (int start = 0; start < words.length && chunks.size() < needed; start += step) {
            int end = Math.min(start + WORDS_PER_CHUNK, words.length);
            chunks.add(String.join(" ", List.of(words).subList(start, end)));
        }
        return chunks;
    }
}
