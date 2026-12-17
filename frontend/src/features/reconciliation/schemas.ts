import { z } from 'zod';

import {
  EXCEPTION_STATUSES,
  MATCH_STATUSES,
  SEVERITIES,
  type ExceptionSeverity,
  type ExceptionStatus,
  type MatchStatus,
} from '@/lib/constants/enums';
import { LIMITS } from '@/lib/constants/limits';
import { UUID_PATTERN, isValidUuid } from '@/lib/utils/validation';
import { readEnumParam, readNumberParam, readParam } from '@/lib/utils/search-params';
import type { BatchResultsQuery, ExceptionListQuery } from '@/features/reconciliation/types';

export const settlementUploadSchema = z.object({
  source: z
    .string()
    .trim()
    .regex(/^[A-Z][A-Z_]{1,29}$/, 'Use an uppercase code such as GATEWAY_CSV (2–30 characters).'),
  businessDate: z
    .string()
    .trim()
    .regex(/^\d{4}-\d{2}-\d{2}$/, 'Use the date format YYYY-MM-DD.')
    .refine((value) => !Number.isNaN(Date.parse(`${value}T00:00:00Z`)), 'Enter a valid date.'),
});

export type SettlementUploadValues = z.infer<typeof settlementUploadSchema>;

export const assignExceptionSchema = z.object({
  assignedTo: z
    .string()
    .trim()
    .max(LIMITS.assignedToMax, `Use ${LIMITS.assignedToMax} characters or fewer.`),
});

export const resolutionNotesSchema = z.object({
  resolutionNotes: z
    .string()
    .trim()
    .min(1, 'Enter a note for the audit record.')
    .max(LIMITS.resolutionNotesMax, `Use ${LIMITS.resolutionNotesMax} characters or fewer.`),
});

export const reopenExceptionSchema = z.object({
  reason: z
    .string()
    .trim()
    .min(1, 'Enter a reason for reopening.')
    .max(LIMITS.resolutionNotesMax, `Use ${LIMITS.resolutionNotesMax} characters or fewer.`),
});

export function parseExceptionFilters(params: URLSearchParams): ExceptionListQuery {
  const status = readEnumParam<ExceptionStatus>(params, 'status', EXCEPTION_STATUSES);
  const severity = readEnumParam<ExceptionSeverity>(params, 'severity', SEVERITIES);
  const categoryRaw = readParam(params, 'category');
  const category = categoryRaw ? categoryRaw.slice(0, LIMITS.categoryMax) : undefined;
  const batchIdRaw = readParam(params, 'batchId');
  const batchId = batchIdRaw && isValidUuid(batchIdRaw) ? batchIdRaw : undefined;
  const page = readNumberParam(params, 'page', 0, { min: 0 });
  const size = readNumberParam(params, 'size', LIMITS.pageSizeDefault, {
    allowed: [20, 50, 100],
  });
  return { status, severity, category, batchId, page, size };
}

export function parseBatchResultsQuery(params: URLSearchParams): BatchResultsQuery {
  const matchStatus = readEnumParam<MatchStatus>(params, 'matchStatus', MATCH_STATUSES);
  const page = readNumberParam(params, 'page', 0, { min: 0 });
  const size = readNumberParam(params, 'size', LIMITS.pageSizeDefault, {
    allowed: [20, 50, 100],
  });
  return { matchStatus, page, size };
}

export const eventIdListSchema = z
  .array(z.string().regex(UUID_PATTERN))
  .min(1, 'Enter at least one event id.')
  .max(LIMITS.requeueIdsMax, `Enter no more than ${LIMITS.requeueIdsMax} event ids.`);
