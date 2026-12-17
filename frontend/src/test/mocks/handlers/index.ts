import { http, HttpResponse, type HttpHandler } from 'msw';

import { FIXTURE_ACCOUNTS, IDS, fixtureInsights, issueTokens, mockState } from '@/test/mocks/data';
import type { TokenRequest } from '@/features/auth/api';
import type { CreateTransactionRequest, TransactionResponse } from '@/features/transactions/types';
import type {
  InvestigationRequest,
  QuestionRequest,
  KnowledgeSearchRequest,
} from '@/features/ai/types';
import type { OutboxRequeueResponse } from '@/features/admin/types';

/** MSW handlers mirror the real backend JSON contracts in docs/API_INTEGRATION.md. */

function errorBody(
  status: number,
  message: string,
  fieldErrors: { field: string; message: string }[] = [],
  path = '/api/v1/mock',
) {
  return HttpResponse.json(
    {
      timestamp: new Date().toISOString(),
      status,
      error: status === 409 ? 'Conflict' : status === 404 ? 'Not Found' : 'Error',
      message,
      path,
      fieldErrors,
    },
    { status, headers: { 'X-Correlation-Id': 'test-correlation-id' } },
  );
}

function pageOf<T>(
  items: T[],
  url: URL,
): { items: T[]; page: number; size: number; totalElements: number; totalPages: number } {
  const page = Math.max(0, Number(url.searchParams.get('page') ?? 0) || 0);
  const size = Math.max(1, Number(url.searchParams.get('size') ?? 20) || 20);
  const start = page * size;
  return {
    items: items.slice(start, start + size),
    page,
    size,
    totalElements: items.length,
    totalPages: items.length === 0 ? 0 : Math.ceil(items.length / size),
  };
}

function authorized(request: Request): boolean {
  return (request.headers.get('authorization') ?? '').startsWith('Bearer ');
}

const REPLAY_TOPICS: Record<string, { sourceTopic: string; dltTopic: string }> = {
  replay: { sourceTopic: 'transaction-events.DLT', dltTopic: 'payment-events.DLT' },
  'payment-events': { sourceTopic: 'payment-events.DLT', dltTopic: 'transaction-events.DLT' },
  'transaction-events': {
    sourceTopic: 'transaction-events.DLT',
    dltTopic: 'reconciliation-events.DLT',
  },
  'reconciliation-events': {
    sourceTopic: 'reconciliation-events.DLT',
    dltTopic: 'notification-events.DLT',
  },
};

/**
 * Parse a multipart request body as raw text. jsdom FormData objects are not compatible with the
 * undici parser used by MSW in Node, so tests read the encoded body directly.
 */
async function readMultipart(request: Request): Promise<Record<string, string>> {
  const text = await request.text();
  const fields: Record<string, string> = {};
  const parts = text.split(/--[^\r\n]+/);
  for (const part of parts) {
    const nameMatch = /name="([^"]+)"/.exec(part);
    if (!nameMatch?.[1]) continue;
    const fileName = /filename="([^"]*)"/.exec(part);
    const separator = part.indexOf('\r\n\r\n');
    const value = separator >= 0 ? part.slice(separator + 4).replace(/\r\n$/, '') : '';
    fields[nameMatch[1]] = fileName?.[1] ?? value;
  }
  return fields;
}

async function handleReplay(request: Request, key: string, path: string) {
  if (!authorized(request)) return errorBody(401, 'Unauthorized');
  let body: unknown = {};
  try {
    body = await request.json();
  } catch {
    body = {};
  }
  mockState.replayCalls.push({ path, body });
  const topic = REPLAY_TOPICS[key] ??
    REPLAY_TOPICS.replay ?? {
      sourceTopic: 'transaction-events.DLT',
      dltTopic: 'payment-events.DLT',
    };
  const maxRecords =
    typeof body === 'object' && body !== null && 'maxRecords' in body
      ? Number((body as { maxRecords?: number }).maxRecords ?? 100)
      : 100;
  const requested = Number.isFinite(maxRecords) ? maxRecords : 100;
  return HttpResponse.json({
    ...topic,
    requested,
    replayed: requested,
    failed: 0,
  });
}

export const handlers: HttpHandler[] = [
  // Auth
  http.post('*/api/v1/auth/token', async ({ request }) => {
    mockState.tokenCalls += 1;
    const body = (await request.json()) as Partial<TokenRequest>;
    const username = body.username ?? '';
    const password = body.password ?? '';
    const account =
      username === FIXTURE_ACCOUNTS.admin.username
        ? FIXTURE_ACCOUNTS.admin
        : username === FIXTURE_ACCOUNTS.operator.username
          ? FIXTURE_ACCOUNTS.operator
          : null;
    if (!account || password !== account.password) {
      return errorBody(401, 'Invalid username or password');
    }
    return HttpResponse.json(issueTokens(account.username, [...account.roles]));
  }),
  http.post('*/api/v1/auth/refresh', async ({ request }) => {
    mockState.refreshCalls += 1;
    const body = (await request.json()) as { refreshToken?: string };
    const entry = body.refreshToken ? mockState.refreshTokens.get(body.refreshToken) : undefined;
    if (!entry) {
      return errorBody(401, 'Refresh token is invalid, expired or already used');
    }
    mockState.refreshTokens.delete(body.refreshToken ?? '');
    return HttpResponse.json(issueTokens(entry.username, entry.roles));
  }),
  http.post('*/api/v1/auth/logout', async ({ request }) => {
    try {
      const body = (await request.json()) as { refreshToken?: string };
      if (body.refreshToken) mockState.refreshTokens.delete(body.refreshToken);
    } catch {
      // Logout body is optional.
    }
    return new HttpResponse(null, { status: 204 });
  }),

  // Transactions
  http.get('*/api/v1/transactions', ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const url = new URL(request.url);
    let items = [...mockState.transactions];
    const status = url.searchParams.get('status');
    const customerId = url.searchParams.get('customerId');
    if (status) items = items.filter((item) => item.status === status);
    if (customerId) items = items.filter((item) => item.customerId === customerId);
    return HttpResponse.json(pageOf(items, url));
  }),
  http.post('*/api/v1/transactions', async ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const key = request.headers.get('idempotency-key');
    if (!key) {
      return errorBody(400, 'Idempotency-Key header is required', [
        { field: 'Idempotency-Key', message: 'must not be blank' },
      ]);
    }
    const body = (await request.json()) as CreateTransactionRequest;
    const existingId = mockState.usedIdempotencyKeys.get(key);
    if (existingId) {
      const existing = mockState.transactions.find((item) => item.id === existingId);
      if (existing) return HttpResponse.json(existing, { status: 200 });
    }
    const created: TransactionResponse = {
      id: `00000000-0000-4000-8000-${String(mockState.transactions.length + 1).padStart(12, '0')}`,
      transactionRef: `TXN-20261217-${String(mockState.transactions.length + 1).padStart(4, '0')}`,
      customerId: body.customerId,
      amount: body.amount,
      currency: body.currency,
      status: 'CREATED',
      paymentMethod: body.paymentMethod,
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString(),
      refundedAt: null,
    };
    mockState.transactions = [created, ...mockState.transactions];
    mockState.usedIdempotencyKeys.set(key, created.id);
    mockState.events[created.id] = [];
    return HttpResponse.json(created, { status: 201 });
  }),
  http.get('*/api/v1/transactions/:id/events', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const id = String(params.id);
    if (!mockState.transactions.some((item) => item.id === id)) {
      return errorBody(404, 'Transaction not found');
    }
    return HttpResponse.json(mockState.events[id] ?? []);
  }),
  http.get('*/api/v1/transactions/:id', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const transaction = mockState.transactions.find((item) => item.id === String(params.id));
    if (!transaction) return errorBody(404, 'Transaction not found');
    return HttpResponse.json(transaction);
  }),
  http.post('*/api/v1/transactions/:id/cancel', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const transaction = mockState.transactions.find((item) => item.id === String(params.id));
    if (!transaction) return errorBody(404, 'Transaction not found');
    if (transaction.status !== 'CREATED' && transaction.status !== 'PROCESSING') {
      return errorBody(409, 'Transaction cannot be cancelled in its current status');
    }
    transaction.status = 'CANCELLED';
    transaction.updatedAt = new Date().toISOString();
    return HttpResponse.json(transaction);
  }),
  http.post('*/api/v1/transactions/:id/refund', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const transaction = mockState.transactions.find((item) => item.id === String(params.id));
    if (!transaction) return errorBody(404, 'Transaction not found');
    if (transaction.status !== 'SUCCESS') {
      return errorBody(409, 'Only SUCCESS transactions can be refunded');
    }
    transaction.status = 'CANCELLED';
    transaction.refundedAt = new Date().toISOString();
    transaction.updatedAt = new Date().toISOString();
    return HttpResponse.json(transaction);
  }),

  // Payments
  http.get('*/api/v1/payments/:id', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    if (String(params.id) !== mockState.payment.payment.id) {
      return errorBody(404, 'Payment not found');
    }
    return HttpResponse.json(mockState.payment);
  }),
  http.post('*/api/v1/payments/:id/retry', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    if (String(params.id) !== mockState.payment.payment.id) {
      return errorBody(404, 'Payment not found');
    }
    if (
      mockState.payment.payment.status === 'SUCCEEDED' ||
      mockState.payment.payment.status === 'REFUNDED'
    ) {
      return errorBody(409, 'Payment cannot be retried in its current status');
    }
    mockState.payment.payment.status = 'SUCCEEDED';
    mockState.payment.payment.attemptNumber += 1;
    mockState.payment.payment.updatedAt = new Date().toISOString();
    mockState.payment.attempts.push({
      attemptNumber: mockState.payment.payment.attemptNumber,
      status: 'SUCCEEDED',
      attemptedAt: new Date().toISOString(),
      requestPayload: { retry: true },
      responsePayload: { status: 'SUCCEEDED' },
    });
    return HttpResponse.json(mockState.payment.payment);
  }),

  // Settlements and reconciliation
  http.post('*/api/v1/settlements/upload', async ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const form = await readMultipart(request);
    const source = form.source;
    const businessDate = form.businessDate;
    const file = form.file;
    if (!source || !businessDate || !file) {
      return errorBody(400, 'file, source and businessDate are required');
    }
    mockState.batch = {
      ...mockState.batch,
      source,
      businessDate,
      status: 'RECEIVED',
      completedAt: null,
    };
    return HttpResponse.json(mockState.batch, { status: 201 });
  }),
  http.post('*/api/v1/reconciliation/run', async ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const body = (await request.json()) as { batchId?: string };
    if (!body.batchId || body.batchId !== mockState.batch.id) {
      return errorBody(404, 'Settlement batch not found');
    }
    mockState.batch = {
      ...mockState.batch,
      status: 'COMPLETED',
      matchedRecords: mockState.findings.MATCHED ?? 0,
      unmatchedRecords: mockState.batch.totalRecords - (mockState.findings.MATCHED ?? 0),
      completedAt: new Date().toISOString(),
    };
    return HttpResponse.json({
      batchId: mockState.batch.id,
      batchReference: mockState.batch.batchReference,
      status: mockState.batch.status,
      totalRecords: mockState.batch.totalRecords,
      matchedRecords: mockState.batch.matchedRecords,
      unmatchedRecords: mockState.batch.unmatchedRecords,
      exceptionsCreated: 2,
      findingsByStatus: mockState.findings,
      completedAt: mockState.batch.completedAt,
    });
  }),
  http.get('*/api/v1/reconciliation/batches/:id', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    if (String(params.id) !== mockState.batch.id) {
      return errorBody(404, 'Settlement batch not found');
    }
    const url = new URL(request.url);
    const matchStatus = url.searchParams.get('matchStatus');
    const filtered = matchStatus
      ? mockState.results.filter((item) => item.matchStatus === matchStatus)
      : mockState.results;
    return HttpResponse.json({
      batch: mockState.batch,
      findingsByStatus: mockState.findings,
      results: pageOf(filtered, url),
    });
  }),
  http.get('*/api/v1/reconciliation/exceptions/insights', ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const url = new URL(request.url);
    const rawDays = Number(url.searchParams.get('days') ?? 7);
    const days = Number.isFinite(rawDays) ? Math.min(90, Math.max(1, Math.round(rawDays))) : 7;
    return HttpResponse.json(fixtureInsights(days));
  }),
  http.get('*/api/v1/reconciliation/exceptions', ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const url = new URL(request.url);
    let items = [...mockState.exceptions];
    const status = url.searchParams.get('status');
    const severity = url.searchParams.get('severity');
    const category = url.searchParams.get('category');
    const batchId = url.searchParams.get('batchId');
    if (status) items = items.filter((item) => item.status === status);
    if (severity) items = items.filter((item) => item.severity === severity);
    if (category) items = items.filter((item) => item.category === category);
    if (batchId) items = items.filter((item) => item.batchId === batchId);
    return HttpResponse.json(pageOf(items, url));
  }),
  http.get('*/api/v1/reconciliation/exceptions/:id', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const exception = mockState.exceptions.find((item) => item.id === String(params.id));
    if (!exception) return errorBody(404, 'Exception not found');
    return HttpResponse.json(exception);
  }),
  http.patch('*/api/v1/reconciliation/exceptions/:id/assignment', async ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const exception = mockState.exceptions.find((item) => item.id === String(params.id));
    if (!exception) return errorBody(404, 'Exception not found');
    if (exception.status !== 'OPEN') return errorBody(409, 'Exception is already closed');
    const body = (await request.json()) as { assignedTo?: string | null };
    const assigned = typeof body.assignedTo === 'string' ? body.assignedTo.trim() : '';
    exception.assignedTo = assigned === '' ? null : assigned;
    return HttpResponse.json(exception);
  }),
  http.patch('*/api/v1/reconciliation/exceptions/:id/ignore', async ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const exception = mockState.exceptions.find((item) => item.id === String(params.id));
    if (!exception) return errorBody(404, 'Exception not found');
    if (exception.status !== 'OPEN') return errorBody(409, 'Exception is already closed');
    const body = (await request.json()) as { resolutionNotes?: string };
    if (!body.resolutionNotes || body.resolutionNotes.trim() === '') {
      return errorBody(400, 'resolutionNotes is required', [
        { field: 'resolutionNotes', message: 'must not be blank' },
      ]);
    }
    exception.status = 'IGNORED';
    exception.resolutionNotes = body.resolutionNotes.trim();
    exception.resolvedBy = 'operator';
    exception.resolvedAt = new Date().toISOString();
    return HttpResponse.json(exception);
  }),
  http.patch('*/api/v1/reconciliation/exceptions/:id/reopen', async ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const exception = mockState.exceptions.find((item) => item.id === String(params.id));
    if (!exception) return errorBody(404, 'Exception not found');
    if (exception.status === 'OPEN') return errorBody(409, 'Exception is already open');
    const body = (await request.json()) as { reason?: string };
    if (!body.reason || body.reason.trim() === '') {
      return errorBody(400, 'reason is required', [
        { field: 'reason', message: 'must not be blank' },
      ]);
    }
    exception.status = 'OPEN';
    exception.resolutionNotes = null;
    exception.resolvedBy = null;
    exception.resolvedAt = null;
    return HttpResponse.json(exception);
  }),
  http.patch('*/api/v1/reconciliation/exceptions/:id', async ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const exception = mockState.exceptions.find((item) => item.id === String(params.id));
    if (!exception) return errorBody(404, 'Exception not found');
    if (exception.status !== 'OPEN') return errorBody(409, 'Exception is already closed');
    const body = (await request.json()) as { resolutionNotes?: string };
    if (!body.resolutionNotes || body.resolutionNotes.trim() === '') {
      return errorBody(400, 'resolutionNotes is required', [
        { field: 'resolutionNotes', message: 'must not be blank' },
      ]);
    }
    exception.status = 'RESOLVED';
    exception.resolutionNotes = body.resolutionNotes.trim();
    exception.resolvedBy = 'operator';
    exception.resolvedAt = new Date().toISOString();
    return HttpResponse.json(exception);
  }),

  // Notifications
  http.get('*/api/v1/notifications', ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const url = new URL(request.url);
    const status = url.searchParams.get('status');
    const items = status
      ? mockState.notifications.filter((item) => item.status === status)
      : [...mockState.notifications];
    return HttpResponse.json(pageOf(items, url));
  }),
  http.get('*/api/v1/notifications/:id', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const notification = mockState.notifications.find((item) => item.id === String(params.id));
    if (!notification) return errorBody(404, 'Notification not found');
    return HttpResponse.json(notification);
  }),

  // AI
  http.post('*/api/v1/ai/investigations', async ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const body = (await request.json()) as InvestigationRequest;
    if (!body.question || body.question.trim() === '' || body.question.length > 1000) {
      return errorBody(400, 'question is required and must be at most 1000 characters', [
        { field: 'question', message: 'must not be blank' },
      ]);
    }
    if (!mockState.exceptions.some((item) => item.id === body.exceptionId)) {
      return errorBody(404, 'Exception not found');
    }
    const investigation = {
      investigationId: IDS.investigation,
      exceptionId: body.exceptionId,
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
    mockState.investigations.set(investigation.investigationId, investigation);
    return HttpResponse.json(investigation, { status: 201 });
  }),
  http.get('*/api/v1/ai/investigations/:id', ({ params, request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const investigation = mockState.investigations.get(String(params.id));
    if (!investigation) return errorBody(404, 'Investigation not found');
    return HttpResponse.json(investigation);
  }),
  http.post('*/api/v1/ai/questions', async ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const body = (await request.json()) as QuestionRequest;
    if (!body.question || body.question.trim() === '' || body.question.length > 500) {
      return errorBody(400, 'question is required and must be at most 500 characters', [
        { field: 'question', message: 'must not be blank' },
      ]);
    }
    const rawDays = typeof body.days === 'number' && Number.isFinite(body.days) ? body.days : 7;
    const days = Math.min(90, Math.max(1, Math.round(rawDays)));
    return HttpResponse.json({
      answer: `Deterministic summary: ${fixtureInsights(days).openTotal} open exceptions in the last ${days} days.`,
      generatedBy: 'deterministic-reconciliation-facts',
      insights: fixtureInsights(days),
    });
  }),
  http.post('*/api/v1/ai/knowledge/search', async ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const body = (await request.json()) as KnowledgeSearchRequest;
    if (!body.query || body.query.trim() === '' || body.query.length > 500) {
      return errorBody(400, 'query is required and must be at most 500 characters', [
        { field: 'query', message: 'must not be blank' },
      ]);
    }
    const topK = Math.min(20, Math.max(1, body.topK ?? 5));
    return HttpResponse.json({ query: body.query, results: mockState.searches.slice(0, topK) });
  }),
  http.post('*/api/v1/ai/knowledge/upload', async ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const form = await readMultipart(request);
    const file = form.file;
    if (!file) return errorBody(400, 'file is required');
    const documentName = form.documentName || file;
    return HttpResponse.json(
      {
        documentId: IDS.document,
        documentName,
        documentType: form.documentType || 'RUNBOOK',
        allowedRoles: (form.roles || 'OPERATOR,ADMIN').split(',').filter(Boolean),
        chunks: 2,
        characters: 120,
        createdAt: new Date().toISOString(),
      },
      { status: 201 },
    );
  }),

  // Admin operations
  http.post('*/api/v1/admin/outbox/:owner/requeue', async ({ request, params }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    const body = (await request.json()) as { eventIds?: string[] };
    mockState.requeueCalls.push({
      path: `/api/v1/admin/outbox/${String(params.owner)}/requeue`,
      body,
    });
    const requested = body.eventIds?.length ?? 0;
    const response: OutboxRequeueResponse = {
      requested,
      requeued: requested,
      notFailed: 0,
      notFound: 0,
    };
    return HttpResponse.json(response);
  }),
  http.post('*/api/v1/admin/dlt/replay', ({ request }) =>
    handleReplay(request, 'replay', '/api/v1/admin/dlt/replay'),
  ),
  http.post('*/api/v1/admin/dlt/:consumer/replay', ({ request, params }) =>
    handleReplay(
      request,
      String(params.consumer),
      `/api/v1/admin/dlt/${String(params.consumer)}/replay`,
    ),
  ),
  http.post('*/api/v1/admin/projection/rebuild', ({ request }) => {
    if (!authorized(request)) return errorBody(401, 'Unauthorized');
    mockState.rebuildCalls += 1;
    return HttpResponse.json({
      rebuildId: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee',
      eventsApplied: 12,
      failedEvents: 0,
      status: 'COMPLETED',
    });
  }),
];
