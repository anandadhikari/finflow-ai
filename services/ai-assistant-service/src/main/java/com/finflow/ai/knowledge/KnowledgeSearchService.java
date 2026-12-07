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

    public KnowledgeSearchResponse search(KnowledgeSearchRequest request) {
        int topK = request.topK() == null ? properties.defaultTopK() : request.topK();
        List<SearchHit> hits = searchContext(request.query(), topK, request.documentType());
        return new KnowledgeSearchResponse(request.query(), hits);
    }

    public List<SearchHit> searchContext(String query, int topK) {
        return searchContext(query, topK, null);
    }

    public List<SearchHit> searchContext(String query, int topK, String documentType) {
        String documentTypeFilter = documentType == null || documentType.isBlank() ? null : documentType;
        return repository.search(vectors.literal(query), documentTypeFilter, topK);
    }
}
