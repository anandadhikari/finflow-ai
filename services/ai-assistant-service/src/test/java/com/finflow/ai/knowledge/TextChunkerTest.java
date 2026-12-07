package com.finflow.ai.knowledge;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextChunkerTest {

    private final TextChunker chunker = new TextChunker();

    @Test
    void keepsAShortDocumentInOneChunk() {
        List<String> chunks = chunker.chunk("  Settlement amount mismatch   needs a manual review.  ", 10);

        assertEquals(1, chunks.size());
        assertEquals("Settlement amount mismatch needs a manual review.", chunks.get(0));
    }

    @Test
    void splitsLongTextIntoOverlappingWindows() {
        String text = IntStream.rangeClosed(1, 130)
                .mapToObj(number -> "w" + number)
                .collect(Collectors.joining(" "));

        List<String> chunks = chunker.chunk(text, 10);

        assertEquals(2, chunks.size());
        assertEquals(120, chunks.get(0).split(" ").length);
        assertEquals(30, chunks.get(1).split(" ").length);
        assertTrue(chunks.get(1).startsWith("w101 "), "the second chunk must overlap the first by 20 words");
        assertTrue(chunks.get(0).endsWith("w120"));
        assertTrue(chunks.get(1).endsWith("w130"));
    }

    @Test
    void rejectsAnEmptyDocument() {
        assertThrows(InvalidKnowledgeDocumentException.class, () -> chunker.chunk("   ", 10));
        assertThrows(InvalidKnowledgeDocumentException.class, () -> chunker.chunk(null, 10));
    }

    @Test
    void rejectsADocumentThatNeedsMoreChunksThanAllowed() {
        String text = IntStream.rangeClosed(1, 1000)
                .mapToObj(number -> "w" + number)
                .collect(Collectors.joining(" "));

        InvalidKnowledgeDocumentException failure = assertThrows(InvalidKnowledgeDocumentException.class,
                () -> chunker.chunk(text, 3));

        assertTrue(failure.getProblems().get(0).contains("limit of 3"));
    }
}
