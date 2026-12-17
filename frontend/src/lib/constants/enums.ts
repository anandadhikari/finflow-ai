import type { StatusTone } from '@/components/common/StatusBadge';

export interface EnumMeta {
  label: string;
  tone: StatusTone;
}

export const TRANSACTION_STATUSES = [
  'CREATED',
  'PROCESSING',
  'SUCCESS',
  'FAILED',
  'CANCELLED',
] as const;
export type TransactionStatus = (typeof TRANSACTION_STATUSES)[number];

export const TRANSACTION_STATUS_META: Record<TransactionStatus, EnumMeta> = {
  CREATED: { label: 'Created', tone: 'neutral' },
  PROCESSING: { label: 'Processing', tone: 'info' },
  SUCCESS: { label: 'Success', tone: 'success' },
  FAILED: { label: 'Failed', tone: 'danger' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' },
};

export const PAYMENT_STATUSES = ['PENDING', 'SUCCEEDED', 'FAILED', 'REFUNDED'] as const;
export type PaymentStatus = (typeof PAYMENT_STATUSES)[number];

export const PAYMENT_STATUS_META: Record<PaymentStatus, EnumMeta> = {
  PENDING: { label: 'Pending', tone: 'warning' },
  SUCCEEDED: { label: 'Succeeded', tone: 'success' },
  FAILED: { label: 'Failed', tone: 'danger' },
  REFUNDED: { label: 'Refunded', tone: 'neutral' },
};

export const BATCH_STATUSES = ['RECEIVED', 'COMPLETED'] as const;
export type BatchStatus = (typeof BATCH_STATUSES)[number];
export const BATCH_STATUS_META: Record<BatchStatus, EnumMeta> = {
  RECEIVED: { label: 'Received', tone: 'info' },
  COMPLETED: { label: 'Completed', tone: 'success' },
};

export const MATCH_STATUSES = [
  'MATCHED',
  'AMOUNT_MISMATCH',
  'MISSING_INTERNAL',
  'MISSING_IN_SETTLEMENT',
  'DUPLICATE_SETTLEMENT',
  'PENDING_TRANSACTION',
  'PENDING_SETTLEMENT',
] as const;
export type MatchStatus = (typeof MATCH_STATUSES)[number];

export const MATCH_STATUS_META: Record<MatchStatus, EnumMeta> = {
  MATCHED: { label: 'Matched', tone: 'success' },
  AMOUNT_MISMATCH: { label: 'Amount mismatch', tone: 'warning' },
  MISSING_INTERNAL: { label: 'Missing internal', tone: 'danger' },
  MISSING_IN_SETTLEMENT: { label: 'Missing in settlement', tone: 'danger' },
  DUPLICATE_SETTLEMENT: { label: 'Duplicate settlement', tone: 'warning' },
  PENDING_TRANSACTION: { label: 'Pending transaction', tone: 'info' },
  PENDING_SETTLEMENT: { label: 'Pending settlement', tone: 'info' },
};

export const EXCEPTION_STATUSES = ['OPEN', 'RESOLVED', 'IGNORED'] as const;
export type ExceptionStatus = (typeof EXCEPTION_STATUSES)[number];
export const EXCEPTION_STATUS_META: Record<ExceptionStatus, EnumMeta> = {
  OPEN: { label: 'Open', tone: 'warning' },
  RESOLVED: { label: 'Resolved', tone: 'success' },
  IGNORED: { label: 'Ignored', tone: 'neutral' },
};

export const SEVERITIES = ['LOW', 'MEDIUM', 'HIGH'] as const;
export type ExceptionSeverity = (typeof SEVERITIES)[number];
export const SEVERITY_META: Record<ExceptionSeverity, EnumMeta> = {
  LOW: { label: 'Low', tone: 'neutral' },
  MEDIUM: { label: 'Medium', tone: 'warning' },
  HIGH: { label: 'High', tone: 'danger' },
};

export const EXCEPTION_CATEGORIES = [
  'AMOUNT_MISMATCH',
  'MISSING_INTERNAL',
  'MISSING_IN_SETTLEMENT',
  'DUPLICATE_SETTLEMENT',
  'PENDING_TRANSACTION',
  'PENDING_SETTLEMENT',
] as const;

export const NOTIFICATION_STATUSES = ['PENDING', 'SENT', 'FAILED'] as const;
export type NotificationStatus = (typeof NOTIFICATION_STATUSES)[number];
export const NOTIFICATION_STATUS_META: Record<NotificationStatus, EnumMeta> = {
  PENDING: { label: 'Pending', tone: 'info' },
  SENT: { label: 'Sent', tone: 'success' },
  FAILED: { label: 'Failed', tone: 'danger' },
};

export const NOTIFICATION_CHANNELS = ['EMAIL', 'WEBHOOK'] as const;
export type NotificationChannel = (typeof NOTIFICATION_CHANNELS)[number];

/** Human label for a raw enum or category value. Unknown values stay readable as-is. */
export function enumLabel(value: string): string {
  const meta =
    (TRANSACTION_STATUS_META as Record<string, EnumMeta | undefined>)[value] ??
    (PAYMENT_STATUS_META as Record<string, EnumMeta | undefined>)[value] ??
    (BATCH_STATUS_META as Record<string, EnumMeta | undefined>)[value] ??
    (MATCH_STATUS_META as Record<string, EnumMeta | undefined>)[value] ??
    (EXCEPTION_STATUS_META as Record<string, EnumMeta | undefined>)[value] ??
    (SEVERITY_META as Record<string, EnumMeta | undefined>)[value] ??
    (NOTIFICATION_STATUS_META as Record<string, EnumMeta | undefined>)[value];
  if (meta) return meta.label;
  return value
    .split('_')
    .map((word) => (word ? word[0] + word.slice(1).toLowerCase() : word))
    .join(' ');
}
