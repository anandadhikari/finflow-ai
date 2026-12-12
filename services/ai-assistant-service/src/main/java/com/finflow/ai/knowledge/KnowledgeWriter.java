package com.finflow.ai.knowledge;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Writes a document and all of its chunks in one transaction, after the embeddings have already been computed,
 * so an external model call never happens while a database transaction is open.
 */
@Component
public class KnowledgeWriter {

    private final KnowledgeRepository repository;
    private final Clock clock;

    public KnowledgeWriter(KnowledgeRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public StoredDocument store(String documentName,
                                String documentType,
                                String content,
                                List<String> roles,
                                List<String> chunkTexts,
                                List<String> embeddingLiterals) {
        Instant now = Instant.now(clock);
        UUID documentId = UUID.randomUUID();
        repository.insertDocument(documentId, documentName, documentType, content, now);
        repository.insertDocumentRoles(documentId, roles);
        repository.insertChunks(IntStream.range(0, chunkTexts.size())
                .mapToObj(index -> new KnowledgeRepository.ChunkInsert(
                        UUID.randomUUID(),
                        documentId,
                        index,
                        chunkTexts.get(index),
                        embeddingLiterals.get(index),
                        "{\"documentType\":\"%s\",\"chunkIndex\":%d}".formatted(documentType, index),
                        now))
                .toList());
        return new StoredDocument(documentId, now);
    }

    public record StoredDocument(UUID documentId, Instant createdAt) {
    }
}
