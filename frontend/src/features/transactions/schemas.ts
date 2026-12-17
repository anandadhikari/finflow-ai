import { z } from 'zod';

import { LIMITS } from '@/lib/constants/limits';
import { TRANSACTION_STATUSES, type TransactionStatus } from '@/lib/constants/enums';
import {
  CURRENCY_PATTERN,
  PAYMENT_METHOD_PATTERN,
  UUID_PATTERN,
  isValidUuid,
} from '@/lib/utils/validation';
import { readEnumParam, readNumberParam, readParam } from '@/lib/utils/search-params';
import type { TransactionFilters } from '@/features/transactions/types';

const AMOUNT_PATTERN = /^(0|[1-9]\d{0,16})(\.\d{1,2})?$/;

export const createTransactionSchema = z.object({
  customerId: z.string().trim().regex(UUID_PATTERN, 'Enter a valid customer UUID.'),
  amount: z
    .string()
    .trim()
    .min(1, 'Enter an amount.')
    .regex(AMOUNT_PATTERN, 'Use digits with up to 2 decimals (no letters, no negative value).')
    .refine((value) => Number(value) > 0, 'Amount must be greater than zero.'),
  currency: z
    .string()
    .trim()
    .regex(CURRENCY_PATTERN, 'Use a 3-letter uppercase currency code, for example INR.'),
  paymentMethod: z
    .string()
    .trim()
    .regex(
      PAYMENT_METHOD_PATTERN,
      'Use an uppercase code such as UPI, CARD, NEFT or NET_BANKING (2–30 characters).',
    ),
});

export type CreateTransactionValues = z.infer<typeof createTransactionSchema>;

export const PAYMENT_METHOD_OPTIONS = ['UPI', 'CARD', 'NEFT', 'NET_BANKING'] as const;
export const CURRENCY_OPTIONS = ['INR', 'USD', 'EUR', 'GBP'] as const;

export function parseTransactionFilters(params: URLSearchParams): TransactionFilters {
  const status = readEnumParam<TransactionStatus>(params, 'status', TRANSACTION_STATUSES);
  const customerIdRaw = readParam(params, 'customerId');
  const customerId = customerIdRaw && isValidUuid(customerIdRaw) ? customerIdRaw : undefined;
  const fromRaw = readParam(params, 'createdFrom');
  const createdFrom = fromRaw && !Number.isNaN(Date.parse(fromRaw)) ? fromRaw : undefined;
  const toRaw = readParam(params, 'createdTo');
  const createdTo = toRaw && !Number.isNaN(Date.parse(toRaw)) ? toRaw : undefined;
  const page = readNumberParam(params, 'page', 0, { min: 0 });
  const size = readNumberParam(params, 'size', LIMITS.pageSizeDefault, {
    allowed: [20, 50, 100],
  });
  return { status, customerId, createdFrom, createdTo, page, size };
}

export const transactionFilterFormSchema = z.object({
  customerId: z
    .string()
    .trim()
    .refine((value) => value === '' || isValidUuid(value), 'Customer ID must be a valid UUID.'),
});

export type TransactionFilterValues = z.infer<typeof transactionFilterFormSchema>;
