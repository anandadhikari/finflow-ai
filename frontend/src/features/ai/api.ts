import { apiClient } from '@/lib/api/client';
import { ENDPOINTS } from '@/lib/api/endpoints';
import type {
  InvestigationRequest,
  InvestigationResponse,
  KnowledgeSearchRequest,
  KnowledgeSearchResponse,
  KnowledgeUploadResponse,
  QuestionRequest,
  QuestionResponse,
} from '@/features/ai/types';

const AI_TIMEOUT_MS = 30_000;

export async function createInvestigation(
  payload: InvestigationRequest,
): Promise<InvestigationResponse> {
  const response = await apiClient.post<InvestigationResponse>(
    ENDPOINTS.ai.investigations,
    payload,
    { timeout: AI_TIMEOUT_MS },
  );
  return response.data;
}

export async function getInvestigation(id: string): Promise<InvestigationResponse> {
  const response = await apiClient.get<InvestigationResponse>(ENDPOINTS.ai.investigation(id));
  return response.data;
}

export async function askQuestion(payload: QuestionRequest): Promise<QuestionResponse> {
  const response = await apiClient.post<QuestionResponse>(ENDPOINTS.ai.questions, payload, {
    timeout: AI_TIMEOUT_MS,
  });
  return response.data;
}

export async function searchKnowledge(
  payload: KnowledgeSearchRequest,
): Promise<KnowledgeSearchResponse> {
  const response = await apiClient.post<KnowledgeSearchResponse>(
    ENDPOINTS.ai.knowledgeSearch,
    payload,
  );
  return response.data;
}

export async function uploadKnowledge(formData: FormData): Promise<KnowledgeUploadResponse> {
  const response = await apiClient.post<KnowledgeUploadResponse>(
    ENDPOINTS.ai.knowledgeUpload,
    formData,
    { timeout: 60_000 },
  );
  return response.data;
}
