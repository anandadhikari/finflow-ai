import type { Page, Route } from '@playwright/test';

import type {
  InvestigationResponse,
  KnowledgeSearchResponse,
  KnowledgeUploadResponse,
  QuestionResponse,
  SearchHit,
} from '../../src/features/ai/types';
import type {
  BatchResultsResponse,
  ExceptionInsightsResponse,
  ExceptionResponse,
  ReconciliationResultResponse,
  ReconciliationSummaryResponse,
  SettlementBatchResponse,
} from '../../src/features/reconciliation/types';
import type { NotificationResponse } from '../../src/features/notifications/types';
import type { PaymentDetailsResponse } from '../../src/features/payments/types';
import type {
  CreateTransactionRequest,
  TransactionEventResponse,
  TransactionResponse,
} from '../../src/features/transactions/types';

/** Deterministic, stateful browser-level API mock for mocked Playwright journeys (no backend). */

function base64Url(value: unknown): string {
  return Buffer.from(JSON.stringify(value)).toString('base64url');
}

function makeToken(payload: Record<string, unknown>): string {
  return `${base64Url({ alg: 'none', typ: 'JWT' })}.${base64Url(payload)}.e2e-signature`;
}

export const E2E_IDS = {
  customer: '33333333-3333-4333-8333-333333333333',
  exception: '66666666-6666-4666-8666-666666666666',
  exception2: '77777777-7777-4777-8777-777777777777',
  batch: '55555555-5555-4555-8555-555555555555',
  transaction: '11111111-1111-4111-8111-111111111111',
  transaction2: '22222222-2222-4222-8222-222222222222',
  payment: '44444444-4444-4444-8444-444444444444',
  notification: '88888888-8888-4888-8888-888888888888',
  notificationFailed: '12121212-1212-4121-8121-121212121212',
  event: '99999999-9999-4999-8999-999999999999',
  result: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
  investigation: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',
  document: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc',
} as const;

const CORS_HEADERS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, POST, PATCH, OPTIONS',
  'Access-Control-Allow-Headers': 'Authorization, Content-Type, Idempotency-Key, X-Correlation-Id',
  'Access-Control-Expose-Headers': 'Retry-After, X-Correlation-Id',
};

const ISO = '2026-12-17T10:15:00.000Z';
const ISO_LATER = '2026-12-17T10:16:00.000Z';

function pageOf<T>(items: T[], url?: URL) {
  const page = Math.max(0, Number(url?.searchParams.get('page') ?? 0) || 0);
  const size = Math.max(1, Number(url?.searchParams.get('size') ?? 20) || 20);
  const start = page * size;
  const slice = url ? items.slice(start, start + size) : items;
  return {
    items: slice,
    page,
    size,
    totalElements: items.length,
    totalPages: items.length === 0 ? 0 : Math.ceil(items.length / size),
  };
}

function insights(days = 7): ExceptionInsightsResponse {
  return {
    generatedAt: ISO,
    windowDays: days,
    from: ISO,
    to: ISO,
    openTotal: 2,
    openBySeverity: { HIGH: 1, MEDIUM: 1, LOW: 0 },
    openByCategory: { AMOUNT_MISMATCH: 1, MISSING_IN_SETTLEMENT: 1 },
    openedThisWindowByCategory: { AMOUNT_MISMATCH: 1, MISSING_IN_SETTLEMENT: 1 },
    openedPreviousWindowByCategory: { AMOUNT_MISMATCH: 2, MISSING_IN_SETTLEMENT: 0 },
    categoryChange: { AMOUNT_MISMATCH: -1, MISSING_IN_SETTLEMENT: 1 },
    oldestOpenAt: ISO,
  };
}

function newState() {
  const transaction: TransactionResponse = {
    id: E2E_IDS.transaction,
    transactionRef: 'TXN-20261217-0001',
    customerId: E2E_IDS.customer,
    amount: 2500,
    currency: 'INR',
    status: 'SUCCESS',
    paymentMethod: 'UPI',
    createdAt: ISO,
    updatedAt: ISO_LATER,
    refundedAt: null,
  };
  const transaction2: TransactionResponse = {
    id: E2E_IDS.transaction2,
    transactionRef: 'TXN-20261217-0002',
    customerId: E2E_IDS.customer,
    amount: 120.5,
    currency: 'INR',
    status: 'CREATED',
    paymentMethod: 'CARD',
    createdAt: ISO_LATER,
    updatedAt: ISO_LATER,
    refundedAt: null,
  };
  const events: Record<string, TransactionEventResponse[]> = {
    [E2E_IDS.transaction]: [
      {
        eventId: E2E_IDS.event,
        eventType: 'TransactionCreated',
        occurredAt: ISO,
        publishedAt: ISO_LATER,
        payload: { transactionId: E2E_IDS.transaction, amount: '2500.00' },
      },
    ],
    [E2E_IDS.transaction2]: [
      {
        eventId: 'ffffffff-ffff-4fff-8fff-ffffffffffff',
        eventType: 'TransactionCreated',
        occurredAt: ISO_LATER,
        publishedAt: null,
        payload: { transactionId: E2E_IDS.transaction2, amount: '120.50' },
      },
    ],
  };
  const payment: PaymentDetailsResponse = {
    payment: {
      id: E2E_IDS.payment,
      transactionId: E2E_IDS.transaction,
      transactionRef: 'TXN-20261217-0001',
      customerId: E2E_IDS.customer,
      amount: 2500,
      currency: 'INR',
      gatewayReference: 'GW-REF-0001',
      status: 'FAILED',
      failureCode: 'GATEWAY_TIMEOUT',
      failureReason: 'Simulated gateway timeout',
      attemptNumber: 1,
      createdAt: ISO,
      updatedAt: ISO_LATER,
      refundedAt: null,
      refundReference: null,
    },
    attempts: [
      {
        attemptNumber: 1,
        status: 'FAILED',
        attemptedAt: ISO_LATER,
        requestPayload: { amount: '2500.00' },
        responsePayload: { status: 'FAILED', failureCode: 'GATEWAY_TIMEOUT' },
      },
    ],
  };
  const batch: SettlementBatchResponse = {
    id: E2E_IDS.batch,
    batchReference: 'BATCH-20261217-0001',
    source: 'GATEWAY_CSV',
    businessDate: '2026-12-17',
    fileChecksum: 'a'.repeat(64),
    totalRecords: 3,
    matchedRecords: 1,
    unmatchedRecords: 2,
    status: 'RECEIVED',
    createdAt: ISO,
    completedAt: null,
  };
  const findings = { MATCHED: 1, AMOUNT_MISMATCH: 1, MISSING_IN_SETTLEMENT: 1 };
  const results: ReconciliationResultResponse[] = [
    {
      id: E2E_IDS.result,
      transactionReference: 'TXN-20261217-0001',
      settlementRecordId: null,
      matchStatus: 'AMOUNT_MISMATCH',
      mismatchReason: 'Settlement amount is lower than expected',
      expectedAmount: 2500,
      actualAmount: 2400,
      createdAt: ISO,
    },
    {
      id: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee',
      transactionReference: 'TXN-20261217-0002',
      settlementRecordId: null,
      matchStatus: 'MISSING_IN_SETTLEMENT',
      mismatchReason: 'No settlement record found',
      expectedAmount: 120.5,
      actualAmount: null,
      createdAt: ISO_LATER,
    },
  ];
  const exception: ExceptionResponse = {
    id: E2E_IDS.exception,
    batchId: E2E_IDS.batch,
    reconciliationResultId: E2E_IDS.result,
    transactionReference: 'TXN-20261217-0001',
    matchStatus: 'AMOUNT_MISMATCH',
    expectedAmount: 2500,
    actualAmount: 2400,
    mismatchReason: 'Settlement amount is lower than expected',
    severity: 'HIGH',
    category: 'AMOUNT_MISMATCH',
    status: 'OPEN',
    assignedTo: null,
    resolutionNotes: null,
    resolvedBy: null,
    createdAt: ISO,
    resolvedAt: null,
  };
  const exception2: ExceptionResponse = {
    ...exception,
    id: E2E_IDS.exception2,
    transactionReference: 'TXN-20261217-0002',
    matchStatus: 'MISSING_IN_SETTLEMENT',
    expectedAmount: 120.5,
    actualAmount: null,
    mismatchReason: 'No settlement record found',
    severity: 'MEDIUM',
    category: 'MISSING_IN_SETTLEMENT',
    createdAt: ISO_LATER,
  };
  const notifications: NotificationResponse[] = [
    {
      id: E2E_IDS.notification,
      eventId: E2E_IDS.event,
      exceptionId: E2E_IDS.exception,
      transactionReference: 'TXN-20261217-0001',
      channel: 'EMAIL',
      recipient: 'ops@example.test',
      subject: 'High severity exception opened',
      body: 'A high severity exception was opened for TXN-20261217-0001.',
      status: 'SENT',
      attempts: 1,
      lastError: null,
      createdAt: ISO,
      sentAt: ISO_LATER,
    },
    {
      id: E2E_IDS.notificationFailed,
      eventId: 'ffffffff-ffff-4fff-8fff-ffffffffffff',
      exceptionId: E2E_IDS.exception2,
      transactionReference: null,
      channel: 'WEBHOOK',
      recipient: null,
      subject: null,
      body: 'Webhook delivery failed.',
      status: 'FAILED',
      attempts: 3,
      lastError: 'Connection refused',
      createdAt: ISO_LATER,
      sentAt: null,
    },
  ];
  const searches: SearchHit[] = [
    {
      chunkId: 'dddddddd-dddd-4ddd-8ddd-dddddddddddd',
      documentName: 'amount-mismatch-runbook.md',
      documentType: 'RUNBOOK',
      chunkContent: 'Check the settlement file amount against the internal transaction amount.',
      similarity: 0.91,
    },
  ];
  const investigations = new Map<string, InvestigationResponse>();
  return {
    transactions: [transaction, transaction2],
    events,
    payment,
    batch,
    findings,
    results,
    exceptions: [exception, exception2],
    notifications,
    searches,
    investigations,
    documents: [] as KnowledgeUploadResponse[],
    replayCalls: [] as string[],
    requeueCalls: [] as string[],
  };
}

export async function mockApi(page: Page, roles: string[] = ['OPERATOR']): Promise<void> {
  const username = roles.includes('ADMIN') ? 'admin' : 'operator';
  const state = newState();
  const tokens = () => {
    const exp = Math.floor(Date.now() / 1000) + 900;
    return {
      accessToken: makeToken({ sub: username, roles, token_use: 'access', exp }),
      refreshToken: 'e2e-refresh-token',
      tokenType: 'Bearer',
      expiresIn: 900,
      roles,
    };
  };

  await page.route('**/api/v1/**', async (route: Route) => {
    const request = route.request();
    const method = request.method();
    const url = new URL(request.url());
    const path = url.pathname;
    const json = (body: unknown, status = 200) =>
      route.fulfill({
        status,
        headers: { ...CORS_HEADERS, 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      });
    const error = (status: number, message: string, fieldErrors: unknown[] = []) =>
      json({ timestamp: ISO, status, error: 'Error', message, path, fieldErrors }, status);
    const body = <T>(): T => (request.postDataJSON() ?? {}) as T;

    if (method === 'OPTIONS') {
      await route.fulfill({ status: 204, headers: CORS_HEADERS });
      return;
    }

    // Auth
    if (path === '/api/v1/auth/token' && method === 'POST') {
      const payload = body<{ username?: string; password?: string }>();
      const validUser =
        (payload.username === 'operator' || payload.username === 'admin') &&
        payload.password === 'secret';
      if (!validUser) return error(401, 'Invalid username or password');
      return json(tokens());
    }
    if (path === '/api/v1/auth/refresh' && method === 'POST') return json(tokens());
    if (path === '/api/v1/auth/logout' && method === 'POST') {
      return route.fulfill({ status: 204, headers: CORS_HEADERS });
    }

    // Transactions
    if (path === '/api/v1/transactions' && method === 'GET') {
      let items = [...state.transactions];
      const status = url.searchParams.get('status');
      const customerId = url.searchParams.get('customerId');
      if (status) items = items.filter((item) => item.status === status);
      if (customerId) items = items.filter((item) => item.customerId === customerId);
      return json(pageOf(items, url));
    }
    if (path === '/api/v1/transactions' && method === 'POST') {
      const payload = body<CreateTransactionRequest>();
      const created: TransactionResponse = {
        id: `00000000-0000-4000-8000-${String(state.transactions.length + 1).padStart(12, '0')}`,
        transactionRef: `TXN-20261217-${String(state.transactions.length + 1).padStart(4, '0')}`,
        customerId: payload.customerId,
        amount: payload.amount,
        currency: payload.currency,
        status: 'CREATED',
        paymentMethod: payload.paymentMethod,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        refundedAt: null,
      };
      state.transactions = [created, ...state.transactions];
      state.events[created.id] = [
        {
          eventId: '0f0f0f0f-0f0f-4f0f-8f0f-0f0f0f0f0f0f',
          eventType: 'TransactionCreated',
          occurredAt: created.createdAt,
          publishedAt: created.createdAt,
          payload: { transactionId: created.id, amount: String(created.amount) },
        },
      ];
      return json(created, 201);
    }
    const txEvents = /^\/api\/v1\/transactions\/([^/]+)\/events$/.exec(path);
    if (txEvents && method === 'GET') {
      const id = decodeURIComponent(txEvents[1] ?? '');
      if (!state.transactions.some((item) => item.id === id))
        return error(404, 'Transaction not found');
      return json(state.events[id] ?? []);
    }
    const txCancel = /^\/api\/v1\/transactions\/([^/]+)\/cancel$/.exec(path);
    if (txCancel && method === 'POST') {
      const tx = state.transactions.find(
        (item) => item.id === decodeURIComponent(txCancel[1] ?? ''),
      );
      if (!tx) return error(404, 'Transaction not found');
      if (tx.status !== 'CREATED' && tx.status !== 'PROCESSING') {
        return error(409, 'Transaction cannot be cancelled in its current status');
      }
      tx.status = 'CANCELLED';
      tx.updatedAt = new Date().toISOString();
      return json(tx);
    }
    const txRefund = /^\/api\/v1\/transactions\/([^/]+)\/refund$/.exec(path);
    if (txRefund && method === 'POST') {
      const tx = state.transactions.find(
        (item) => item.id === decodeURIComponent(txRefund[1] ?? ''),
      );
      if (!tx) return error(404, 'Transaction not found');
      if (tx.status !== 'SUCCESS') return error(409, 'Only SUCCESS transactions can be refunded');
      tx.status = 'CANCELLED';
      tx.refundedAt = new Date().toISOString();
      tx.updatedAt = new Date().toISOString();
      return json(tx);
    }
    const txDetail = /^\/api\/v1\/transactions\/([^/]+)$/.exec(path);
    if (txDetail && method === 'GET') {
      const tx = state.transactions.find(
        (item) => item.id === decodeURIComponent(txDetail[1] ?? ''),
      );
      if (!tx) return error(404, 'Transaction not found');
      return json(tx);
    }

    // Payments
    const paymentRetry = /^\/api\/v1\/payments\/([^/]+)\/retry$/.exec(path);
    if (paymentRetry && method === 'POST') {
      if (decodeURIComponent(paymentRetry[1] ?? '') !== state.payment.payment.id) {
        return error(404, 'Payment not found');
      }
      const payment = state.payment.payment;
      if (payment.status === 'SUCCEEDED' || payment.status === 'REFUNDED') {
        return error(409, 'Payment cannot be retried in its current status');
      }
      payment.status = 'SUCCEEDED';
      payment.attemptNumber += 1;
      payment.updatedAt = new Date().toISOString();
      state.payment.attempts.push({
        attemptNumber: payment.attemptNumber,
        status: 'SUCCEEDED',
        attemptedAt: payment.updatedAt,
        requestPayload: { retry: true },
        responsePayload: { status: 'SUCCEEDED' },
      });
      return json(payment);
    }
    const paymentDetail = /^\/api\/v1\/payments\/([^/]+)$/.exec(path);
    if (paymentDetail && method === 'GET') {
      if (decodeURIComponent(paymentDetail[1] ?? '') !== state.payment.payment.id) {
        return error(404, 'Payment not found');
      }
      return json(state.payment);
    }

    // Settlements and reconciliation
    if (path === '/api/v1/settlements/upload' && method === 'POST') {
      const raw = request.postData() ?? '';
      const source = /name="source"\r?\n\r?\n([^\r\n]+)/.exec(raw)?.[1] ?? 'GATEWAY_CSV';
      const businessDate = /name="businessDate"\r?\n\r?\n([^\r\n]+)/.exec(raw)?.[1] ?? '2026-12-17';
      state.batch = { ...state.batch, source, businessDate, status: 'RECEIVED', completedAt: null };
      return json(state.batch, 201);
    }
    if (path === '/api/v1/reconciliation/run' && method === 'POST') {
      const payload = body<{ batchId?: string }>();
      if (!payload.batchId || payload.batchId !== state.batch.id) {
        return error(404, 'Settlement batch not found');
      }
      const matched = state.findings.MATCHED ?? 0;
      state.batch = {
        ...state.batch,
        status: 'COMPLETED',
        matchedRecords: matched,
        unmatchedRecords: state.batch.totalRecords - matched,
        completedAt: new Date().toISOString(),
      };
      const summary: ReconciliationSummaryResponse = {
        batchId: state.batch.id,
        batchReference: state.batch.batchReference,
        status: state.batch.status,
        totalRecords: state.batch.totalRecords,
        matchedRecords: state.batch.matchedRecords,
        unmatchedRecords: state.batch.unmatchedRecords,
        exceptionsCreated: 2,
        findingsByStatus: state.findings,
        completedAt: state.batch.completedAt,
      };
      return json(summary);
    }
    const batchDetail = /^\/api\/v1\/reconciliation\/batches\/([^/]+)$/.exec(path);
    if (batchDetail && method === 'GET') {
      if (decodeURIComponent(batchDetail[1] ?? '') !== state.batch.id) {
        return error(404, 'Settlement batch not found');
      }
      const matchStatus = url.searchParams.get('matchStatus');
      const filtered = matchStatus
        ? state.results.filter((item) => item.matchStatus === matchStatus)
        : state.results;
      const response: BatchResultsResponse = {
        batch: state.batch,
        findingsByStatus: state.findings,
        results: pageOf(filtered, url),
      };
      return json(response);
    }
    if (path === '/api/v1/reconciliation/exceptions/insights' && method === 'GET') {
      const rawDays = Number(url.searchParams.get('days') ?? 7);
      const days = Number.isFinite(rawDays) ? Math.min(90, Math.max(1, Math.round(rawDays))) : 7;
      return json(insights(days));
    }
    if (path === '/api/v1/reconciliation/exceptions' && method === 'GET') {
      let items = [...state.exceptions];
      const status = url.searchParams.get('status');
      const severity = url.searchParams.get('severity');
      const category = url.searchParams.get('category');
      const batchId = url.searchParams.get('batchId');
      if (status) items = items.filter((item) => item.status === status);
      if (severity) items = items.filter((item) => item.severity === severity);
      if (category) items = items.filter((item) => item.category === category);
      if (batchId) items = items.filter((item) => item.batchId === batchId);
      return json(pageOf(items, url));
    }
    const exceptionAction =
      /^\/api\/v1\/reconciliation\/exceptions\/([^/]+)\/(assignment|ignore|reopen)$/.exec(path);
    if (exceptionAction && method === 'PATCH') {
      const ex = state.exceptions.find(
        (item) => item.id === decodeURIComponent(exceptionAction[1] ?? ''),
      );
      if (!ex) return error(404, 'Exception not found');
      const action = exceptionAction[2];
      if (action === 'assignment') {
        if (ex.status !== 'OPEN') return error(409, 'Exception is already closed');
        const payload = body<{ assignedTo?: string | null }>();
        ex.assignedTo =
          typeof payload.assignedTo === 'string' && payload.assignedTo.trim() !== ''
            ? payload.assignedTo.trim()
            : null;
        return json(ex);
      }
      if (action === 'reopen') {
        if (ex.status === 'OPEN') return error(409, 'Exception is already open');
        const payload = body<{ reason?: string }>();
        if (!payload.reason || payload.reason.trim() === '') {
          return error(400, 'reason is required', [
            { field: 'reason', message: 'must not be blank' },
          ]);
        }
        ex.status = 'OPEN';
        ex.resolutionNotes = null;
        ex.resolvedBy = null;
        ex.resolvedAt = null;
        return json(ex);
      }
      if (ex.status !== 'OPEN') return error(409, 'Exception is already closed');
      const payload = body<{ resolutionNotes?: string }>();
      if (!payload.resolutionNotes || payload.resolutionNotes.trim() === '') {
        return error(400, 'resolutionNotes is required', [
          { field: 'resolutionNotes', message: 'must not be blank' },
        ]);
      }
      ex.status = 'IGNORED';
      ex.resolutionNotes = payload.resolutionNotes.trim();
      ex.resolvedBy = username;
      ex.resolvedAt = new Date().toISOString();
      return json(ex);
    }
    const exceptionDetail = /^\/api\/v1\/reconciliation\/exceptions\/([^/]+)$/.exec(path);
    if (exceptionDetail && method === 'GET') {
      const ex = state.exceptions.find(
        (item) => item.id === decodeURIComponent(exceptionDetail[1] ?? ''),
      );
      if (!ex) return error(404, 'Exception not found');
      return json(ex);
    }
    if (exceptionDetail && method === 'PATCH') {
      const ex = state.exceptions.find(
        (item) => item.id === decodeURIComponent(exceptionDetail[1] ?? ''),
      );
      if (!ex) return error(404, 'Exception not found');
      if (ex.status !== 'OPEN') return error(409, 'Exception is already closed');
      const payload = body<{ resolutionNotes?: string }>();
      if (!payload.resolutionNotes || payload.resolutionNotes.trim() === '') {
        return error(400, 'resolutionNotes is required', [
          { field: 'resolutionNotes', message: 'must not be blank' },
        ]);
      }
      ex.status = 'RESOLVED';
      ex.resolutionNotes = payload.resolutionNotes.trim();
      ex.resolvedBy = username;
      ex.resolvedAt = new Date().toISOString();
      return json(ex);
    }

    // Notifications
    if (path === '/api/v1/notifications' && method === 'GET') {
      const status = url.searchParams.get('status');
      const items = status
        ? state.notifications.filter((item) => item.status === status)
        : [...state.notifications];
      return json(pageOf(items, url));
    }
    const notificationDetail = /^\/api\/v1\/notifications\/([^/]+)$/.exec(path);
    if (notificationDetail && method === 'GET') {
      const item = state.notifications.find(
        (entry) => entry.id === decodeURIComponent(notificationDetail[1] ?? ''),
      );
      if (!item) return error(404, 'Notification not found');
      return json(item);
    }

    // AI
    if (path === '/api/v1/ai/investigations' && method === 'POST') {
      const payload = body<{ exceptionId?: string; question?: string }>();
      if (!payload.question || payload.question.trim() === '') {
        return error(400, 'question is required', [
          { field: 'question', message: 'must not be blank' },
        ]);
      }
      if (!state.exceptions.some((item) => item.id === payload.exceptionId)) {
        return error(404, 'Exception not found');
      }
      const investigation: InvestigationResponse = {
        investigationId: E2E_IDS.investigation,
        exceptionId: payload.exceptionId ?? E2E_IDS.exception,
        category: 'AMOUNT_MISMATCH',
        summary: 'The settlement amount is lower than the internal transaction amount.',
        possibleCauses: ['Settlement file was truncated', 'Fee deduction applied by the gateway'],
        recommendedActions: ['Compare the settlement row with the transaction record'],
        sources: ['amount-mismatch-runbook.md'],
        degraded: false,
        cached: false,
        modelName: 'test-model',
        createdAt: new Date().toISOString(),
      };
      state.investigations.set(investigation.investigationId, investigation);
      return json(investigation, 201);
    }
    const investigationDetail = /^\/api\/v1\/ai\/investigations\/([^/]+)$/.exec(path);
    if (investigationDetail && method === 'GET') {
      const item = state.investigations.get(decodeURIComponent(investigationDetail[1] ?? ''));
      if (!item) return error(404, 'Investigation not found');
      return json(item);
    }
    if (path === '/api/v1/ai/questions' && method === 'POST') {
      const payload = body<{ question?: string; days?: number | null }>();
      if (!payload.question || payload.question.trim() === '') {
        return error(400, 'question is required', [
          { field: 'question', message: 'must not be blank' },
        ]);
      }
      const days =
        typeof payload.days === 'number' && Number.isFinite(payload.days)
          ? Math.min(90, Math.max(1, Math.round(payload.days)))
          : 7;
      const response: QuestionResponse = {
        answer: `Deterministic summary: ${insights(days).openTotal} open exceptions in the last ${days} days.`,
        generatedBy: 'deterministic-reconciliation-facts',
        insights: insights(days),
      };
      return json(response);
    }
    if (path === '/api/v1/ai/knowledge/search' && method === 'POST') {
      const payload = body<{ query?: string; topK?: number }>();
      if (!payload.query || payload.query.trim() === '') {
        return error(400, 'query is required', [{ field: 'query', message: 'must not be blank' }]);
      }
      const response: KnowledgeSearchResponse = {
        query: payload.query,
        results: state.searches.slice(0, Math.min(20, Math.max(1, payload.topK ?? 5))),
      };
      return json(response);
    }
    if (path === '/api/v1/ai/knowledge/upload' && method === 'POST') {
      const raw = request.postData() ?? '';
      const fileName = /filename="([^"]*)"/.exec(raw)?.[1] ?? 'document.txt';
      const documentName = /name="documentName"\r?\n\r?\n([^\r\n]+)/.exec(raw)?.[1] ?? fileName;
      const documentType = /name="documentType"\r?\n\r?\n([^\r\n]+)/.exec(raw)?.[1] ?? 'RUNBOOK';
      const rolesField = /name="roles"\r?\n\r?\n([^\r\n]*)/.exec(raw)?.[1] ?? '';
      const result: KnowledgeUploadResponse = {
        documentId: E2E_IDS.document,
        documentName,
        documentType,
        allowedRoles: rolesField.split(',').filter(Boolean),
        chunks: 2,
        characters: 120,
        createdAt: new Date().toISOString(),
      };
      state.documents.push(result);
      return json(result, 201);
    }

    // Admin operations
    if (
      path.startsWith('/api/v1/admin/outbox/') &&
      path.endsWith('/requeue') &&
      method === 'POST'
    ) {
      state.requeueCalls.push(path);
      const payload = body<{ eventIds?: string[] }>();
      const requested = payload.eventIds?.length ?? 0;
      return json({ requested, requeued: requested, notFailed: 0, notFound: 0 });
    }
    if (/^\/api\/v1\/admin\/dlt\/(?:[^/]+\/)?replay$/.test(path) && method === 'POST') {
      state.replayCalls.push(path);
      const payload = body<{ maxRecords?: number }>();
      const requested = payload.maxRecords ?? 100;
      const topics: Record<string, { sourceTopic: string; dltTopic: string }> = {
        'payment-events': {
          sourceTopic: 'payment-events.DLT',
          dltTopic: 'transaction-events.DLT',
        },
        'transaction-events': {
          sourceTopic: 'transaction-events.DLT',
          dltTopic: 'reconciliation-events.DLT',
        },
        'reconciliation-events': {
          sourceTopic: 'reconciliation-events.DLT',
          dltTopic: 'notification-events.DLT',
        },
      };
      const key = path.split('/').slice(-2)[0] ?? 'replay';
      const topic = topics[key] ?? {
        sourceTopic: 'transaction-events.DLT',
        dltTopic: 'payment-events.DLT',
      };
      return json({ ...topic, requested, replayed: requested, failed: 0 });
    }
    if (path === '/api/v1/admin/projection/rebuild' && method === 'POST') {
      return json({
        rebuildId: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee',
        eventsApplied: 12,
        failedEvents: 0,
        status: 'COMPLETED',
      });
    }

    return error(404, `No mock handler for ${method} ${path}`);
  });
}
