import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import { getPayment, retryPayment } from '@/features/payments/api';
import { normalizeApiError } from '@/lib/api/errors';

export const paymentKeys = {
  all: ['payments'] as const,
  detail: (id: string) => ['payments', 'detail', id] as const,
};

export function usePaymentQuery(id: string) {
  return useQuery({
    queryKey: paymentKeys.detail(id),
    queryFn: () => getPayment(id),
    enabled: id !== '',
    staleTime: 15_000,
  });
}

export function useRetryPaymentMutation(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => retryPayment(id),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: paymentKeys.detail(id) });
    },
    onError: (error) => {
      if (normalizeApiError(error).status === 409) {
        void queryClient.invalidateQueries({ queryKey: paymentKeys.detail(id) });
      }
    },
  });
}

/** Browser-only recent payment ids convenience (never a source of truth). */
export const RECENT_PAYMENT_IDS_KEY = 'finflow:recent-payment-ids';

export function readRecentPaymentIds(): string[] {
  try {
    const raw = window.localStorage.getItem(RECENT_PAYMENT_IDS_KEY);
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    return Array.isArray(parsed)
      ? parsed.filter((value): value is string => typeof value === 'string')
      : [];
  } catch {
    return [];
  }
}

export function saveRecentPaymentId(id: string): string[] {
  const next = [id, ...readRecentPaymentIds().filter((value) => value !== id)].slice(0, 10);
  try {
    window.localStorage.setItem(RECENT_PAYMENT_IDS_KEY, JSON.stringify(next));
  } catch {
    // Storage is optional.
  }
  return next;
}

export function clearRecentPaymentIds(): void {
  try {
    window.localStorage.removeItem(RECENT_PAYMENT_IDS_KEY);
  } catch {
    // Storage is optional.
  }
}
