package com.finflow.ai.controller;

import com.finflow.ai.dto.KnowledgeSearchRequest;
import com.finflow.ai.dto.KnowledgeSearchResponse;
import com.finflow.ai.dto.KnowledgeUploadResponse;
import com.finflow.ai.knowledge.KnowledgeIngestionService;
import com.finflow.ai.knowledge.KnowledgeSearchService;
import com.finflow.ai.security.CurrentRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/ai/knowledge")
@Validated
@Tag(name = "AI knowledge", description = "Runbooks and troubleshooting documents used by RAG")
public class KnowledgeController {

    private final KnowledgeIngestionService ingestionService;
    private final KnowledgeSearchService searchService;

    public KnowledgeController(KnowledgeIngestionService ingestionService,
                               KnowledgeSearchService searchService) {
        this.ingestionService = ingestionService;
        this.searchService = searchService;
    }

    @PostMapping("/upload")
    @Operation(summary = "Upload a runbook",
            description = """
                    Markdown or plain text only. The document is chunked, embedded by the local embedding model
                    and stored in pgvector. Uploading the same document name twice returns 409.""")
    public ResponseEntity<KnowledgeUploadResponse> upload(
            @Parameter(description = "Runbook file (.md, .markdown or .txt)", required = true)
            @RequestParam("file") MultipartFile file,
            @Parameter(description = "Document type used for filtering retrieval, for example RUNBOOK")
            @RequestParam(defaultValue = "RUNBOOK")
            @Pattern(regexp = "^[A-Z][A-Z_]{1,29}$", message = "documentType must be upper-case, for example RUNBOOK")
            String documentType,
            @RequestParam(required = false) @Size(max = 200) String documentName,
            @Parameter(description = "Comma-separated roles allowed to retrieve it: OPERATOR, ADMIN "
                    + "(default both)")
            @RequestParam(required = false) @Size(max = 100) String roles) {

        KnowledgeUploadResponse response = ingestionService.ingest(file, documentType, documentName, roles);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/search")
    @Operation(summary = "Search the knowledge base",
            description = "Cosine similarity over pgvector, optionally filtered by document type.")
    public KnowledgeSearchResponse search(@Valid @RequestBody KnowledgeSearchRequest request,
                                          Authentication authentication) {
        return searchService.search(request, CurrentRole.of(authentication));
    }
}
