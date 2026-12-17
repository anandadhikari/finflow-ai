import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import {
  cancelTransaction,
  createTransaction,
  getTransaction,
  getTransactionEvents,
  listTransactions,
  refundTransaction,
} from '@/features/transactions/api';
import type { CreateTransactionRequest, TransactionFilters } from '@/features/transactions/types';
import { normalizeApiError } from '@/lib/api/errors';

export const transactionKeys = {
  all: ['transactions'] as const,
  lists: () => ['transactions', 'list'] as const,
  list: (filters: TransactionFilters) => ['transactions', 'list', filters] as const,
  detail: (id: string) => ['transactions', 'detail', id] as const,
  events: (id: string) => ['transactions', 'events', id] as const,
};

export function useTransactionsQuery(filters: TransactionFilters) {
  return useQuery({
    queryKey: transactionKeys.list(filters),
    queryFn: () => listTransactions(filters),
    staleTime: 15_000,
    placeholderData: (previous) => previous,
  });
}

export function useTransactionQuery(id: string, enabled = true) {
  return useQuery({
    queryKey: transactionKeys.detail(id),
    queryFn: () => getTransaction(id),
    enabled: enabled && id !== '',
    staleTime: 15_000,
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return status === 'CREATED' || status === 'PROCESSING' ? 3000 : false;
    },
  });
}

export function useTransactionEventsQuery(
  id: string,
  options: { enabled?: boolean; poll?: boolean } = {},
) {
  return useQuery({
    queryKey: transactionKeys.events(id),
    queryFn: () => getTransactionEvents(id),
    enabled: (options.enabled ?? true) && id !== '',
    staleTime: 15_000,
    refetchInterval: (query) => {
      if (options.poll) return 3000;
      const events = query.state.data;
      return events?.some((event) => event.publishedAt === null) ? 3000 : false;
    },
  });
}

export function useCreateTransactionMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (variables: { payload: CreateTransactionRequest; idempotencyKey: string }) =>
      createTransaction(variables.payload, variables.idempotencyKey),
    onSuccess: (transaction) => {
      queryClient.setQueryData(transactionKeys.detail(transaction.id), transaction);
      void queryClient.invalidateQueries({ queryKey: transactionKeys.lists() });
    },
  });
}

export function useCancelTransactionMutation(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => cancelTransaction(id),
    onSuccess: (transaction) => {
      queryClient.setQueryData(transactionKeys.detail(id), transaction);
      void queryClient.invalidateQueries({ queryKey: transactionKeys.lists() });
      void queryClient.invalidateQueries({ queryKey: transactionKeys.events(id) });
    },
    onError: (error) => {
      if (normalizeApiError(error).status === 409) {
        void queryClient.invalidateQueries({ queryKey: transactionKeys.detail(id) });
        void queryClient.invalidateQueries({ queryKey: transactionKeys.events(id) });
      }
    },
  });
}

export function useRefundTransactionMutation(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => refundTransaction(id),
    onSuccess: (transaction) => {
      queryClient.setQueryData(transactionKeys.detail(id), transaction);
      void queryClient.invalidateQueries({ queryKey: transactionKeys.lists() });
      void queryClient.invalidateQueries({ queryKey: transactionKeys.events(id) });
    },
    onError: (error) => {
      if (normalizeApiError(error).status === 409) {
        void queryClient.invalidateQueries({ queryKey: transactionKeys.detail(id) });
        void queryClient.invalidateQueries({ queryKey: transactionKeys.events(id) });
      }
    },
  });
}
