import type { ExceptionInsightsResponse } from '@/features/reconciliation/types';

export interface InvestigationRequest {
  exceptionId: string;
  question: string;
}

export interface InvestigationResponse {
  investigationId: string;
  exceptionId: string;
  category: string;
  summary: string;
  possibleCauses: string[];
  recommendedActions: string[];
  sources: string[];
  degraded: boolean;
  cached: boolean;
  modelName: string;
  createdAt: string;
}

export interface QuestionRequest {
  question: string;
  days?: number | null;
}

export interface QuestionResponse {
  answer: string;
  generatedBy: string;
  insights: ExceptionInsightsResponse;
}

export interface KnowledgeSearchRequest {
  query: string;
  topK?: number;
  documentType?: string;
}

export interface SearchHit {
  chunkId: string;
  documentName: string;
  documentType: string;
  chunkContent: string;
  similarity: number;
}

export interface KnowledgeSearchResponse {
  query: string;
  results: SearchHit[];
}

export interface KnowledgeUploadResponse {
  documentId: string;
  documentName: string;
  documentType: string;
  allowedRoles: string[];
  chunks: number;
  characters: number;
  createdAt: string;
}
