import { apiClient } from '@/lib/api/client';
import { ENDPOINTS } from '@/lib/api/endpoints';
import { buildQueryString } from '@/lib/utils/search-params';
import type { PageResponse } from '@/types/api';
import type {
  BatchResultsQuery,
  BatchResultsResponse,
  ExceptionInsightsResponse,
  ExceptionListQuery,
  ExceptionResponse,
  ReconciliationSummaryResponse,
  SettlementBatchResponse,
} from '@/features/reconciliation/types';

export async function uploadSettlement(
  formData: FormData,
): Promise<{ batch: SettlementBatchResponse; duplicate: boolean }> {
  const response = await apiClient.post<SettlementBatchResponse>(
    ENDPOINTS.settlements.upload,
    formData,
    { timeout: 60_000 },
  );
  // 201 means a new batch; 200 means an identical file for the same source and date.
  return { batch: response.data, duplicate: response.status === 200 };
}

export async function runReconciliation(batchId: string): Promise<ReconciliationSummaryResponse> {
  const response = await apiClient.post<ReconciliationSummaryResponse>(
    ENDPOINTS.reconciliation.run,
    { batchId },
  );
  return response.data;
}

export async function getBatchResults(
  id: string,
  query: BatchResultsQuery,
): Promise<BatchResultsResponse> {
  const qs = buildQueryString({
    matchStatus: query.matchStatus,
    page: query.page,
    size: query.size,
  });
  const response = await apiClient.get<BatchResultsResponse>(
    `${ENDPOINTS.reconciliation.batch(id)}?${qs}`,
  );
  return response.data;
}

export async function listExceptions(
  query: ExceptionListQuery,
): Promise<PageResponse<ExceptionResponse>> {
  const qs = buildQueryString({
    status: query.status,
    severity: query.severity,
    category: query.category,
    batchId: query.batchId,
    page: query.page,
    size: query.size,
  });
  const response = await apiClient.get<PageResponse<ExceptionResponse>>(
    `${ENDPOINTS.reconciliation.exceptions}?${qs}`,
  );
  return response.data;
}

export async function getExceptionInsights(days: number): Promise<ExceptionInsightsResponse> {
  const response = await apiClient.get<ExceptionInsightsResponse>(
    `${ENDPOINTS.reconciliation.exceptionInsights}?${buildQueryString({ days })}`,
  );
  return response.data;
}

export async function getException(id: string): Promise<ExceptionResponse> {
  const response = await apiClient.get<ExceptionResponse>(ENDPOINTS.reconciliation.exception(id));
  return response.data;
}

export async function resolveException(
  id: string,
  resolutionNotes: string,
): Promise<ExceptionResponse> {
  const response = await apiClient.patch<ExceptionResponse>(
    ENDPOINTS.reconciliation.exception(id),
    { resolutionNotes },
  );
  return response.data;
}

export async function assignException(
  id: string,
  assignedTo: string | null,
): Promise<ExceptionResponse> {
  const response = await apiClient.patch<ExceptionResponse>(
    ENDPOINTS.reconciliation.exceptionAssignment(id),
    { assignedTo },
  );
  return response.data;
}

export async function ignoreException(
  id: string,
  resolutionNotes: string,
): Promise<ExceptionResponse> {
  const response = await apiClient.patch<ExceptionResponse>(
    ENDPOINTS.reconciliation.exceptionIgnore(id),
    { resolutionNotes },
  );
  return response.data;
}

export async function reopenException(id: string, reason: string): Promise<ExceptionResponse> {
  const response = await apiClient.patch<ExceptionResponse>(
    ENDPOINTS.reconciliation.exceptionReopen(id),
    { reason },
  );
  return response.data;
}
