import type { TransactionStatus } from '@/lib/constants/enums';

export type { TransactionStatus };

/** Amount is a JSON number in REST responses (gap G6); Money accepts number or string. */
export type MoneyValue = number | string;

export interface CreateTransactionRequest {
  customerId: string;
  amount: number;
  currency: string;
  paymentMethod: string;
}

export interface TransactionResponse {
  id: string;
  transactionRef: string;
  customerId: string;
  amount: MoneyValue;
  currency: string;
  status: TransactionStatus;
  paymentMethod: string;
  createdAt: string;
  updatedAt: string;
  refundedAt: string | null;
}

export interface TransactionEventResponse {
  eventId: string;
  eventType: string;
  occurredAt: string;
  publishedAt: string | null;
  payload: unknown;
}

export interface TransactionListQuery {
  status?: TransactionStatus | undefined;
  customerId?: string | undefined;
  createdFrom?: string | undefined;
  createdTo?: string | undefined;
  page: number;
  size: number;
}

export type TransactionFilters = TransactionListQuery;
