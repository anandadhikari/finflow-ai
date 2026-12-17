import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import {
  askQuestion,
  createInvestigation,
  getInvestigation,
  searchKnowledge,
  uploadKnowledge,
} from '@/features/ai/api';
import type {
  InvestigationRequest,
  KnowledgeSearchRequest,
  QuestionRequest,
} from '@/features/ai/types';
import { normalizeApiError } from '@/lib/api/errors';

export const aiKeys = {
  all: ['ai'] as const,
  investigation: (id: string) => ['ai', 'investigation', id] as const,
  knowledge: () => ['ai', 'knowledge'] as const,
  knowledgeSearch: (request: KnowledgeSearchRequest) =>
    ['ai', 'knowledge', 'search', request] as const,
};

export function useInvestigationQuery(id: string, enabled = false) {
  return useQuery({
    queryKey: aiKeys.investigation(id),
    queryFn: () => getInvestigation(id),
    enabled: enabled && id !== '',
    staleTime: 5 * 60_000,
  });
}

/** AI investigation mutation: no automatic retry. A timeout needs a manual retry. */
export function useCreateInvestigationMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: InvestigationRequest) => createInvestigation(payload),
    onSuccess: (result) => {
      queryClient.setQueryData(aiKeys.investigation(result.investigationId), result);
    },
  });
}

export function useAskQuestionMutation() {
  return useMutation({
    mutationFn: (payload: QuestionRequest) => askQuestion(payload),
    onError: (error) => normalizeApiError(error),
  });
}

export function useKnowledgeSearchMutation() {
  return useMutation({
    mutationFn: (payload: KnowledgeSearchRequest) => searchKnowledge(payload),
  });
}

export function useKnowledgeUploadMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (formData: FormData) => uploadKnowledge(formData),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: aiKeys.knowledge() });
    },
  });
}
