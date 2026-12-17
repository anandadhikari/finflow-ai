import type { MoneyValue } from '@/features/transactions/types';
import type { PaymentStatus } from '@/lib/constants/enums';

export type { PaymentStatus, MoneyValue };

export interface PaymentResponse {
  id: string;
  transactionId: string;
  transactionRef: string;
  customerId: string;
  amount: MoneyValue;
  currency: string;
  gatewayReference: string;
  status: PaymentStatus;
  failureCode: string | null;
  failureReason: string | null;
  attemptNumber: number;
  createdAt: string;
  updatedAt: string;
  refundedAt: string | null;
  refundReference: string | null;
}

export interface PaymentAttemptResponse {
  attemptNumber: number;
  status: 'SUCCEEDED' | 'FAILED';
  attemptedAt: string;
  requestPayload: unknown | null;
  responsePayload: unknown | null;
}

export interface PaymentDetailsResponse {
  payment: PaymentResponse;
  attempts: PaymentAttemptResponse[];
}
