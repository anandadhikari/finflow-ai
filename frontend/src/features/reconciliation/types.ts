import type { MoneyValue } from '@/features/transactions/types';
import type {
  BatchStatus,
  ExceptionSeverity,
  ExceptionStatus,
  MatchStatus,
} from '@/lib/constants/enums';

export type { BatchStatus, ExceptionSeverity, ExceptionStatus, MatchStatus, MoneyValue };

export interface SettlementBatchResponse {
  id: string;
  batchReference: string;
  source: string;
  businessDate: string;
  fileChecksum: string;
  totalRecords: number;
  matchedRecords: number;
  unmatchedRecords: number;
  status: BatchStatus;
  createdAt: string;
  completedAt: string | null;
}

export interface ReconciliationSummaryResponse {
  batchId: string;
  batchReference: string;
  status: BatchStatus;
  totalRecords: number;
  matchedRecords: number;
  unmatchedRecords: number;
  exceptionsCreated: number;
  findingsByStatus: Record<string, number>;
  completedAt: string | null;
}

export interface ReconciliationResultResponse {
  id: string;
  transactionReference: string;
  settlementRecordId: string | null;
  matchStatus: MatchStatus;
  mismatchReason: string | null;
  expectedAmount: MoneyValue | null;
  actualAmount: MoneyValue | null;
  createdAt: string;
}

export interface BatchResultsResponse {
  batch: SettlementBatchResponse;
  findingsByStatus: Record<string, number>;
  results: {
    items: ReconciliationResultResponse[];
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
  };
}

export interface ExceptionResponse {
  id: string;
  batchId: string;
  reconciliationResultId: string;
  transactionReference: string;
  matchStatus: MatchStatus;
  expectedAmount: MoneyValue | null;
  actualAmount: MoneyValue | null;
  mismatchReason: string | null;
  severity: ExceptionSeverity;
  category: string;
  status: ExceptionStatus;
  assignedTo: string | null;
  resolutionNotes: string | null;
  resolvedBy: string | null;
  createdAt: string;
  resolvedAt: string | null;
}

export interface ExceptionInsightsResponse {
  generatedAt: string;
  windowDays: number;
  from: string;
  to: string;
  openTotal: number;
  openBySeverity: Record<string, number>;
  openByCategory: Record<string, number>;
  openedThisWindowByCategory: Record<string, number>;
  openedPreviousWindowByCategory: Record<string, number>;
  categoryChange: Record<string, number>;
  oldestOpenAt: string | null;
}

export interface ExceptionListQuery {
  status?: ExceptionStatus | undefined;
  severity?: ExceptionSeverity | undefined;
  category?: string | undefined;
  batchId?: string | undefined;
  page: number;
  size: number;
}

export interface BatchResultsQuery {
  matchStatus?: MatchStatus | undefined;
  page: number;
  size: number;
}

export interface RecentBatch {
  id: string;
  batchReference: string;
  source: string;
  businessDate: string;
  createdAt: string;
}
