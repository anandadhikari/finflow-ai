package com.finflow.ai.knowledge;

import com.finflow.ai.config.AiProperties;
import com.finflow.ai.dto.KnowledgeUploadResponse;
import com.finflow.ai.exception.AiUnavailableException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ingests a runbook: validate, chunk, embed, then store the document and its chunks atomically.
 *
 * <p>Embedding happens before the write transaction because a model call must not hold a database connection.
 * Markdown, plain text and PDF are accepted; PDF text is extracted in memory with Apache PDFBox and then goes
 * through the same chunking and embedding path as the other formats.
 */
@Service
public class KnowledgeIngestionService {

    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of(".md", ".markdown", ".txt", ".pdf");
    private static final Set<String> ALLOWED_ROLES = Set.of("OPERATOR", "ADMIN");
    private static final List<String> DEFAULT_ROLES = List.of("ADMIN", "OPERATOR");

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

    public KnowledgeUploadResponse ingest(MultipartFile file, String documentType, String documentName,
                                          String roles) {
        String name = resolveName(file, documentName);
        List<String> allowedRoles = resolveRoles(roles);
        String content = read(file, name);
        List<String> chunks = chunker.chunk(content, properties.maxChunks());

        if (repository.findDocumentIdByName(name).isPresent()) {
            throw new DuplicateKnowledgeDocumentException(name);
        }
        List<String> embeddingLiterals = chunks.stream().map(vectors::literal).toList();

        KnowledgeWriter.StoredDocument stored;
        try {
            stored = writer.store(name, documentType, content, allowedRoles, chunks, embeddingLiterals);
        } catch (DataIntegrityViolationException conflict) {
            throw new DuplicateKnowledgeDocumentException(name);
        }

        return new KnowledgeUploadResponse(
                stored.documentId(), name, documentType, allowedRoles, chunks.size(), content.length(),
                stored.createdAt());
    }

    /** A comma-separated subset of OPERATOR/ADMIN; omitting it keeps the document visible to both. */
    private static List<String> resolveRoles(String roles) {
        if (roles == null || roles.isBlank()) {
            return DEFAULT_ROLES;
        }
        List<String> parsed = Arrays.stream(roles.split(","))
                .map(String::trim)
                .filter(role -> !role.isBlank())
                .map(role -> role.toUpperCase(Locale.ROOT))
                .distinct()
                .sorted()
                .toList();
        if (parsed.isEmpty() || !ALLOWED_ROLES.containsAll(parsed)) {
            throw new InvalidKnowledgeDocumentException(List.of(
                    "roles must be a comma-separated subset of OPERATOR, ADMIN"));
        }
        return parsed;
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
                    "Only Markdown (.md, .markdown), plain text (.txt) and PDF (.pdf) documents are supported"));
        }
        return name;
    }

    private static String read(MultipartFile file, String name) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException failure) {
            throw new AiUnavailableException("The uploaded file could not be read", failure);
        }
        String content = name.toLowerCase(Locale.ROOT).endsWith(".pdf")
                ? extractPdf(bytes)
                : new String(bytes, StandardCharsets.UTF_8);
        if (content.isBlank()) {
            throw new InvalidKnowledgeDocumentException(List.of("The uploaded file is empty"));
        }
        return content;
    }

    /** In-memory extraction: the uploaded bytes are never written to disk. */
    private static String extractPdf(byte[] bytes) {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            String text = new PDFTextStripper().getText(document);
            if (text.isBlank()) {
                throw new InvalidKnowledgeDocumentException(List.of(
                        "The PDF contains no extractable text (is it a scan?)"));
            }
            return text;
        } catch (InvalidKnowledgeDocumentException invalid) {
            throw invalid;
        } catch (IOException failure) {
            throw new InvalidKnowledgeDocumentException(List.of("The PDF could not be parsed"));
        }
    }
}
