import { apiClient } from '@/lib/api/client';
import { ENDPOINTS } from '@/lib/api/endpoints';
import type {
  DltReplayResponse,
  OutboxOwner,
  OutboxRequeueResponse,
  ProjectionRebuildResponse,
  ReplayConsumer,
} from '@/features/admin/types';

const OUTBOX_ENDPOINTS: Record<OutboxOwner, string> = {
  transactions: ENDPOINTS.admin.requeueTransactions,
  payments: ENDPOINTS.admin.requeuePayments,
  reconciliation: ENDPOINTS.admin.requeueReconciliation,
};

const REPLAY_ENDPOINTS: Record<ReplayConsumer, string> = {
  'payment-service': ENDPOINTS.admin.replayTransactionEvents,
  'transaction-service': ENDPOINTS.admin.replayPaymentEvents,
  'reconciliation-service': ENDPOINTS.admin.replayReconciliationEvents,
  'notification-service': ENDPOINTS.admin.replayNotificationEvents,
};

export interface ReplayOption {
  value: ReplayConsumer;
  service: string;
  topic: string;
  endpoint: string;
}

export const REPLAY_OPTIONS: readonly ReplayOption[] = [
  {
    value: 'payment-service',
    service: 'payment-service',
    topic: 'transaction-events.DLT',
    endpoint: ENDPOINTS.admin.replayTransactionEvents,
  },
  {
    value: 'transaction-service',
    service: 'transaction-service',
    topic: 'payment-events.DLT',
    endpoint: ENDPOINTS.admin.replayPaymentEvents,
  },
  {
    value: 'reconciliation-service',
    service: 'reconciliation-service',
    topic: 'transaction-events.DLT',
    endpoint: ENDPOINTS.admin.replayReconciliationEvents,
  },
  {
    value: 'notification-service',
    service: 'notification-service',
    topic: 'reconciliation-events.DLT',
    endpoint: ENDPOINTS.admin.replayNotificationEvents,
  },
];

export async function requeueOutbox(
  owner: OutboxOwner,
  eventIds: string[],
): Promise<OutboxRequeueResponse> {
  const response = await apiClient.post<OutboxRequeueResponse>(OUTBOX_ENDPOINTS[owner], {
    eventIds,
  });
  return response.data;
}

export async function replayDlt(
  consumer: ReplayConsumer,
  maxRecords: number | undefined,
): Promise<DltReplayResponse> {
  const endpoint = REPLAY_ENDPOINTS[consumer];
  const response = await apiClient.post<DltReplayResponse>(
    endpoint,
    maxRecords === undefined ? {} : { maxRecords },
  );
  return response.data;
}

/** Rebuild replays the whole transaction-events topic; a live run over 27,083 events took 44 s. */
export const REBUILD_TIMEOUT_MS = 180_000;

export async function rebuildProjection(): Promise<ProjectionRebuildResponse> {
  const response = await apiClient.post<ProjectionRebuildResponse>(
    ENDPOINTS.admin.rebuildProjection,
    undefined,
    { timeout: REBUILD_TIMEOUT_MS },
  );
  return response.data;
}

export { OUTBOX_ENDPOINTS, REPLAY_ENDPOINTS };
