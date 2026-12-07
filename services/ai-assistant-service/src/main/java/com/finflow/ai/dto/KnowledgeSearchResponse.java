package com.finflow.ai.dto;

import com.finflow.ai.knowledge.SearchHit;

import java.util.List;

public record KnowledgeSearchResponse(String query, List<SearchHit> results) {
}
