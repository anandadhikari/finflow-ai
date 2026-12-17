/** Gateway API paths. All paths are relative to VITE_API_BASE_URL and start with /api/v1. */
export const API_PREFIX = '/api/v1';

export const ENDPOINTS = {
  auth: {
    token: `${API_PREFIX}/auth/token`,
    refresh: `${API_PREFIX}/auth/refresh`,
    logout: `${API_PREFIX}/auth/logout`,
  },
  transactions: {
    list: `${API_PREFIX}/transactions`,
    create: `${API_PREFIX}/transactions`,
    detail: (id: string) => `${API_PREFIX}/transactions/${encodeURIComponent(id)}`,
    events: (id: string) => `${API_PREFIX}/transactions/${encodeURIComponent(id)}/events`,
    cancel: (id: string) => `${API_PREFIX}/transactions/${encodeURIComponent(id)}/cancel`,
    refund: (id: string) => `${API_PREFIX}/transactions/${encodeURIComponent(id)}/refund`,
  },
  payments: {
    detail: (id: string) => `${API_PREFIX}/payments/${encodeURIComponent(id)}`,
    retry: (id: string) => `${API_PREFIX}/payments/${encodeURIComponent(id)}/retry`,
  },
  settlements: {
    upload: `${API_PREFIX}/settlements/upload`,
  },
  reconciliation: {
    run: `${API_PREFIX}/reconciliation/run`,
    batch: (id: string) => `${API_PREFIX}/reconciliation/batches/${encodeURIComponent(id)}`,
    exceptions: `${API_PREFIX}/reconciliation/exceptions`,
    exceptionInsights: `${API_PREFIX}/reconciliation/exceptions/insights`,
    exception: (id: string) => `${API_PREFIX}/reconciliation/exceptions/${encodeURIComponent(id)}`,
    exceptionAssignment: (id: string) =>
      `${API_PREFIX}/reconciliation/exceptions/${encodeURIComponent(id)}/assignment`,
    exceptionIgnore: (id: string) =>
      `${API_PREFIX}/reconciliation/exceptions/${encodeURIComponent(id)}/ignore`,
    exceptionReopen: (id: string) =>
      `${API_PREFIX}/reconciliation/exceptions/${encodeURIComponent(id)}/reopen`,
  },
  notifications: {
    list: `${API_PREFIX}/notifications`,
    detail: (id: string) => `${API_PREFIX}/notifications/${encodeURIComponent(id)}`,
  },
  ai: {
    investigations: `${API_PREFIX}/ai/investigations`,
    investigation: (id: string) => `${API_PREFIX}/ai/investigations/${encodeURIComponent(id)}`,
    questions: `${API_PREFIX}/ai/questions`,
    knowledgeSearch: `${API_PREFIX}/ai/knowledge/search`,
    knowledgeUpload: `${API_PREFIX}/ai/knowledge/upload`,
  },
  admin: {
    requeueTransactions: `${API_PREFIX}/admin/outbox/transactions/requeue`,
    requeuePayments: `${API_PREFIX}/admin/outbox/payments/requeue`,
    requeueReconciliation: `${API_PREFIX}/admin/outbox/reconciliation/requeue`,
    replayPaymentEvents: `${API_PREFIX}/admin/dlt/payment-events/replay`,
    replayTransactionEvents: `${API_PREFIX}/admin/dlt/replay`,
    replayReconciliationEvents: `${API_PREFIX}/admin/dlt/transaction-events/replay`,
    replayNotificationEvents: `${API_PREFIX}/admin/dlt/reconciliation-events/replay`,
    rebuildProjection: `${API_PREFIX}/admin/projection/rebuild`,
  },
} as const;

export const AUTH_PATHS: readonly string[] = [
  ENDPOINTS.auth.token,
  ENDPOINTS.auth.refresh,
  ENDPOINTS.auth.logout,
];
