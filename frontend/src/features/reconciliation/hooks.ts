import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import {
  assignException,
  getBatchResults,
  getException,
  getExceptionInsights,
  ignoreException,
  listExceptions,
  reopenException,
  resolveException,
  runReconciliation,
  uploadSettlement,
} from '@/features/reconciliation/api';
import type {
  BatchResultsQuery,
  ExceptionListQuery,
  ExceptionResponse,
  RecentBatch,
} from '@/features/reconciliation/types';
import { normalizeApiError } from '@/lib/api/errors';
import { LIMITS } from '@/lib/constants/limits';

export const reconciliationKeys = {
  all: ['reconciliation'] as const,
  batch: (id: string, query?: BatchResultsQuery) =>
    query
      ? (['reconciliation', 'batches', id, query] as const)
      : (['reconciliation', 'batches', id] as const),
  exceptions: () => ['reconciliation', 'exceptions'] as const,
  exceptionLists: () => ['reconciliation', 'exceptions', 'list'] as const,
  exceptionList: (query: ExceptionListQuery) =>
    ['reconciliation', 'exceptions', 'list', query] as const,
  exceptionDetail: (id: string) => ['reconciliation', 'exceptions', 'detail', id] as const,
  exceptionInsights: (days: number) => ['reconciliation', 'exceptions', 'insights', days] as const,
};

export function useBatchResultsQuery(id: string, query: BatchResultsQuery) {
  return useQuery({
    queryKey: reconciliationKeys.batch(id, query),
    queryFn: () => getBatchResults(id, query),
    enabled: id !== '',
    staleTime: 15_000,
    placeholderData: (previous) => previous,
  });
}

export function useExceptionsQuery(query: ExceptionListQuery) {
  return useQuery({
    queryKey: reconciliationKeys.exceptionList(query),
    queryFn: () => listExceptions(query),
    staleTime: 15_000,
    placeholderData: (previous) => previous,
  });
}

export function useExceptionInsightsQuery(days: number) {
  return useQuery({
    queryKey: reconciliationKeys.exceptionInsights(days),
    queryFn: () => getExceptionInsights(days),
    staleTime: 30_000,
  });
}

export function useExceptionQuery(id: string) {
  return useQuery({
    queryKey: reconciliationKeys.exceptionDetail(id),
    queryFn: () => getException(id),
    enabled: id !== '',
    staleTime: 15_000,
  });
}

export function useUploadSettlementMutation() {
  return useMutation({ mutationFn: uploadSettlement });
}

export function useRunReconciliationMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (batchId: string) => runReconciliation(batchId),
    onSuccess: (_summary, batchId) => {
      void queryClient.invalidateQueries({ queryKey: reconciliationKeys.batch(batchId) });
      void queryClient.invalidateQueries({ queryKey: reconciliationKeys.exceptions() });
    },
  });
}

function invalidateExceptionListsAndInsights(queryClient: ReturnType<typeof useQueryClient>) {
  void queryClient.invalidateQueries({ queryKey: reconciliationKeys.exceptionLists() });
  void queryClient.invalidateQueries({
    queryKey: [...reconciliationKeys.exceptions(), 'insights'],
  });
  void queryClient.invalidateQueries({ queryKey: ['insights'] });
}

function useExceptionAction<TVariables>(
  id: string,
  mutationFn: (variables: TVariables) => Promise<ExceptionResponse>,
) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn,
    onSuccess: (exception) => {
      queryClient.setQueryData(reconciliationKeys.exceptionDetail(id), exception);
      invalidateExceptionListsAndInsights(queryClient);
    },
    onError: (error) => {
      if (normalizeApiError(error).status === 409) {
        void queryClient.invalidateQueries({ queryKey: reconciliationKeys.exceptionDetail(id) });
        invalidateExceptionListsAndInsights(queryClient);
      }
    },
  });
}

export function useResolveExceptionMutation(id: string) {
  return useExceptionAction(id, (notes: string) => resolveException(id, notes));
}

export function useIgnoreExceptionMutation(id: string) {
  return useExceptionAction(id, (notes: string) => ignoreException(id, notes));
}

export function useReopenExceptionMutation(id: string) {
  return useExceptionAction(id, (reason: string) => reopenException(id, reason));
}

export function useAssignExceptionMutation(id: string) {
  return useExceptionAction(id, (assignedTo: string | null) => assignException(id, assignedTo));
}

/** Recent settlement batches, stored in this browser only (the backend has no list endpoint). */
export const RECENT_BATCHES_KEY = 'finflow:recent-batches';

export function readRecentBatches(): RecentBatch[] {
  try {
    const raw = window.localStorage.getItem(RECENT_BATCHES_KEY);
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(
      (item): item is RecentBatch =>
        typeof item === 'object' &&
        item !== null &&
        typeof (item as RecentBatch).id === 'string' &&
        typeof (item as RecentBatch).batchReference === 'string',
    );
  } catch {
    return [];
  }
}

export function saveRecentBatch(batch: RecentBatch): RecentBatch[] {
  const next = [batch, ...readRecentBatches().filter((item) => item.id !== batch.id)].slice(
    0,
    LIMITS.recentItemsMax,
  );
  try {
    window.localStorage.setItem(RECENT_BATCHES_KEY, JSON.stringify(next));
  } catch {
    // Storage is optional.
  }
  return next;
}

export function removeRecentBatch(id: string): RecentBatch[] {
  const next = readRecentBatches().filter((item) => item.id !== id);
  try {
    window.localStorage.setItem(RECENT_BATCHES_KEY, JSON.stringify(next));
  } catch {
    // Storage is optional.
  }
  return next;
}

export function clearRecentBatches(): void {
  try {
    window.localStorage.removeItem(RECENT_BATCHES_KEY);
  } catch {
    // Storage is optional.
  }
}
