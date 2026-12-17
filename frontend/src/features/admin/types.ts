export interface OutboxRequeueResponse {
  requested: number;
  requeued: number;
  notFailed: number;
  notFound: number;
}

export interface DltReplayResponse {
  sourceTopic: string;
  dltTopic: string;
  requested: number;
  replayed: number;
  failed: number;
}

export interface ProjectionRebuildResponse {
  rebuildId: string;
  eventsApplied: number;
  failedEvents: number;
  status: 'STARTED' | 'COMPLETED' | 'FAILED' | string;
}

export type OutboxOwner = 'transactions' | 'payments' | 'reconciliation';
export type ReplayConsumer =
  'payment-service' | 'transaction-service' | 'reconciliation-service' | 'notification-service';
