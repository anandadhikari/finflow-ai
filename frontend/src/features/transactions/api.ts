import { apiClient } from '@/lib/api/client';
import { ENDPOINTS } from '@/lib/api/endpoints';
import { buildQueryString } from '@/lib/utils/search-params';
import type { PageResponse } from '@/types/api';
import type {
  CreateTransactionRequest,
  TransactionEventResponse,
  TransactionListQuery,
  TransactionResponse,
} from '@/features/transactions/types';

export async function listTransactions(
  query: TransactionListQuery,
): Promise<PageResponse<TransactionResponse>> {
  const qs = buildQueryString({
    status: query.status,
    customerId: query.customerId,
    createdFrom: query.createdFrom,
    createdTo: query.createdTo,
    page: query.page,
    size: query.size,
  });
  const response = await apiClient.get<PageResponse<TransactionResponse>>(
    `${ENDPOINTS.transactions.list}?${qs}`,
  );
  return response.data;
}

export async function getTransaction(id: string): Promise<TransactionResponse> {
  const response = await apiClient.get<TransactionResponse>(ENDPOINTS.transactions.detail(id));
  return response.data;
}

export async function getTransactionEvents(id: string): Promise<TransactionEventResponse[]> {
  const response = await apiClient.get<TransactionEventResponse[]>(
    ENDPOINTS.transactions.events(id),
  );
  return response.data;
}

export async function createTransaction(
  payload: CreateTransactionRequest,
  idempotencyKey: string,
): Promise<TransactionResponse> {
  const response = await apiClient.post<TransactionResponse>(
    ENDPOINTS.transactions.create,
    payload,
    {
      headers: { 'Idempotency-Key': idempotencyKey },
    },
  );
  return response.data;
}

export async function cancelTransaction(id: string): Promise<TransactionResponse> {
  const response = await apiClient.post<TransactionResponse>(ENDPOINTS.transactions.cancel(id));
  return response.data;
}

export async function refundTransaction(id: string): Promise<TransactionResponse> {
  const response = await apiClient.post<TransactionResponse>(ENDPOINTS.transactions.refund(id));
  return response.data;
}
