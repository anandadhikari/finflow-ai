package com.finflow.ai.knowledge;

import com.finflow.ai.config.AiProperties;
import com.finflow.ai.dto.KnowledgeSearchRequest;
import com.finflow.ai.dto.KnowledgeSearchResponse;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class KnowledgeSearchService {

    private final KnowledgeRepository repository;
    private final VectorFactory vectors;
    private final AiProperties properties;

    public KnowledgeSearchService(KnowledgeRepository repository,
                                  VectorFactory vectors,
                                  AiProperties properties) {
        this.repository = repository;
        this.vectors = vectors;
        this.properties = properties;
    }

    public KnowledgeSearchResponse search(KnowledgeSearchRequest request, String role) {
        int topK = request.topK() == null ? properties.defaultTopK() : request.topK();
        List<SearchHit> hits = searchContext(request.query(), topK, request.documentType(), role);
        return new KnowledgeSearchResponse(request.query(), hits);
    }

    public List<SearchHit> searchContext(String query, int topK, String role) {
        return searchContext(query, topK, null, role);
    }

    /**
     * Retrieval is always scoped to one role; there is no unrestricted overload, so a new caller cannot
     * accidentally bypass the document-level restriction.
     */
    public List<SearchHit> searchContext(String query, int topK, String documentType, String role) {
        String documentTypeFilter = documentType == null || documentType.isBlank() ? null : documentType;
        return repository.search(vectors.literal(query), documentTypeFilter, role, topK);
    }
}
