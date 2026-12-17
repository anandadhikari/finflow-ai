import { apiClient } from '@/lib/api/client';
import { ENDPOINTS } from '@/lib/api/endpoints';
import type { PaymentDetailsResponse, PaymentResponse } from '@/features/payments/types';

export async function getPayment(id: string): Promise<PaymentDetailsResponse> {
  const response = await apiClient.get<PaymentDetailsResponse>(ENDPOINTS.payments.detail(id));
  return response.data;
}

export async function retryPayment(id: string): Promise<PaymentResponse> {
  const response = await apiClient.post<PaymentResponse>(ENDPOINTS.payments.retry(id));
  return response.data;
}
