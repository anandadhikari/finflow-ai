package com.finflow.ai.knowledge;

import com.finflow.ai.config.AiProperties;
import com.finflow.ai.dto.KnowledgeUploadResponse;
import com.finflow.ai.exception.AiUnavailableException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ingests a runbook: validate, chunk, embed, then store the document and its chunks atomically.
 *
 * <p>Embedding happens before the write transaction because a model call must not hold a database connection.
 * Only Markdown and plain text are accepted for now; PDF extraction needs a document-parsing dependency that
 * `AGENTS.md` rule 6 requires the owner to approve.
 */
@Service
public class KnowledgeIngestionService {

    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of(".md", ".markdown", ".txt");

    private final TextChunker chunker;
    private final VectorFactory vectors;
    private final KnowledgeRepository repository;
    private final KnowledgeWriter writer;
    private final AiProperties properties;

    public KnowledgeIngestionService(TextChunker chunker,
                                     VectorFactory vectors,
                                     KnowledgeRepository repository,
                                     KnowledgeWriter writer,
                                     AiProperties properties) {
        this.chunker = chunker;
        this.vectors = vectors;
        this.repository = repository;
        this.writer = writer;
        this.properties = properties;
    }

    public KnowledgeUploadResponse ingest(MultipartFile file, String documentType, String documentName) {
        String name = resolveName(file, documentName);
        String content = read(file);
        List<String> chunks = chunker.chunk(content, properties.maxChunks());

        if (repository.findDocumentIdByName(name).isPresent()) {
            throw new DuplicateKnowledgeDocumentException(name);
        }
        List<String> embeddingLiterals = chunks.stream().map(vectors::literal).toList();

        KnowledgeWriter.StoredDocument stored;
        try {
            stored = writer.store(name, documentType, content, chunks, embeddingLiterals);
        } catch (DataIntegrityViolationException conflict) {
            throw new DuplicateKnowledgeDocumentException(name);
        }

        return new KnowledgeUploadResponse(
                stored.documentId(), name, documentType, chunks.size(), content.length(), stored.createdAt());
    }

    private static String resolveName(MultipartFile file, String documentName) {
        String name = documentName == null || documentName.isBlank()
                ? file.getOriginalFilename()
                : documentName.trim();
        if (name == null || name.isBlank()) {
            throw new InvalidKnowledgeDocumentException(List.of("The document needs a name"));
        }
        if (name.length() > 200) {
            throw new InvalidKnowledgeDocumentException(List.of("The document name is longer than 200 characters"));
        }
        String lowerCase = name.toLowerCase(Locale.ROOT);
        if (SUPPORTED_EXTENSIONS.stream().noneMatch(lowerCase::endsWith)) {
            throw new InvalidKnowledgeDocumentException(List.of(
                    "Only Markdown (.md, .markdown) and plain text (.txt) documents are supported"));
        }
        return name;
    }

    private static String read(MultipartFile file) {
        try {
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            if (content.isBlank()) {
                throw new InvalidKnowledgeDocumentException(List.of("The uploaded file is empty"));
            }
            return content;
        } catch (IOException failure) {
            throw new AiUnavailableException("The uploaded file could not be read", failure);
        }
    }
}
