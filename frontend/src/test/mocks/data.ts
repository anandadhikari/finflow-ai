import { makeFakeToken } from '@/test/fake-token';
import type { TokenResponse } from '@/stores/auth-store';
import type { TransactionResponse, TransactionEventResponse } from '@/features/transactions/types';
import type { PaymentDetailsResponse, PaymentResponse } from '@/features/payments/types';
import type {
  BatchResultsResponse,
  ExceptionInsightsResponse,
  ExceptionResponse,
  SettlementBatchResponse,
} from '@/features/reconciliation/types';
import type { NotificationResponse } from '@/features/notifications/types';
import type { InvestigationResponse, SearchHit } from '@/features/ai/types';

/** Anonymized deterministic fixture ids. No real customer data or credentials. */
export const IDS = {
  transaction: '11111111-1111-4111-8111-111111111111',
  transaction2: '22222222-2222-4222-8222-222222222222',
  customer: '33333333-3333-4333-8333-333333333333',
  payment: '44444444-4444-4444-8444-444444444444',
  batch: '55555555-5555-4555-8555-555555555555',
  exception: '66666666-6666-4666-8666-666666666666',
  exception2: '77777777-7777-4777-8777-777777777777',
  notification: '88888888-8888-4888-8888-888888888888',
  event: '99999999-9999-4999-8999-999999999999',
  result: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
  investigation: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',
  document: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc',
  chunk: 'dddddddd-dddd-4ddd-8ddd-dddddddddddd',
} as const;

export const FIXTURE_ACCOUNTS = {
  operator: { username: 'operator', password: 'secret', roles: ['OPERATOR'] },
  admin: { username: 'admin', password: 'secret', roles: ['ADMIN'] },
} as const;

function iso(offsetMs = 0): string {
  return new Date(Date.UTC(2026, 11, 17, 10, 15, 0) + offsetMs).toISOString();
}

export interface MockState {
  refreshTokens: Map<string, { username: string; roles: string[] }>;
  rotation: number;
  refreshCalls: number;
  tokenCalls: number;
  transactions: TransactionResponse[];
  events: Record<string, TransactionEventResponse[]>;
  usedIdempotencyKeys: Map<string, string>;
  payment: PaymentDetailsResponse;
  batch: SettlementBatchResponse;
  findings: Record<string, number>;
  results: BatchResultsResponse['results']['items'];
  exceptions: ExceptionResponse[];
  notifications: NotificationResponse[];
  searches: SearchHit[];
  investigations: Map<string, InvestigationResponse>;
  requeueCalls: { path: string; body: unknown }[];
  replayCalls: { path: string; body: unknown }[];
  rebuildCalls: number;
}

function makeTransaction(overrides: Partial<TransactionResponse> = {}): TransactionResponse {
  return {
    id: IDS.transaction,
    transactionRef: 'TXN-20261217-0001',
    customerId: IDS.customer,
    amount: 2500.0,
    currency: 'INR',
    status: 'SUCCESS',
    paymentMethod: 'UPI',
    createdAt: iso(),
    updatedAt: iso(60_000),
    refundedAt: null,
    ...overrides,
  };
}

function makeException(overrides: Partial<ExceptionResponse> = {}): ExceptionResponse {
  return {
    id: IDS.exception,
    batchId: IDS.batch,
    reconciliationResultId: IDS.result,
    transactionReference: 'TXN-20261217-0001',
    matchStatus: 'AMOUNT_MISMATCH',
    expectedAmount: 2500.0,
    actualAmount: 2400.0,
    mismatchReason: 'Settlement amount is lower than expected',
    severity: 'HIGH',
    category: 'AMOUNT_MISMATCH',
    status: 'OPEN',
    assignedTo: null,
    resolutionNotes: null,
    resolvedBy: null,
    createdAt: iso(),
    resolvedAt: null,
    ...overrides,
  };
}

export function createMockState(): MockState {
  const batch: SettlementBatchResponse = {
    id: IDS.batch,
    batchReference: 'BATCH-20261217-0001',
    source: 'GATEWAY_CSV',
    businessDate: '2026-12-17',
    fileChecksum: 'a'.repeat(64),
    totalRecords: 3,
    matchedRecords: 1,
    unmatchedRecords: 2,
    status: 'RECEIVED',
    createdAt: iso(),
    completedAt: null,
  };
  const findings = {
    MATCHED: 1,
    AMOUNT_MISMATCH: 1,
    MISSING_IN_SETTLEMENT: 1,
  };
  const results: BatchResultsResponse['results']['items'] = [
    {
      id: IDS.result,
      transactionReference: 'TXN-20261217-0001',
      settlementRecordId: null,
      matchStatus: 'AMOUNT_MISMATCH',
      mismatchReason: 'Settlement amount is lower than expected',
      expectedAmount: 2500.0,
      actualAmount: 2400.0,
      createdAt: iso(),
    },
    {
      id: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee',
      transactionReference: 'TXN-20261217-0002',
      settlementRecordId: null,
      matchStatus: 'MISSING_IN_SETTLEMENT',
      mismatchReason: 'No settlement record found',
      expectedAmount: 120.5,
      actualAmount: null,
      createdAt: iso(1000),
    },
  ];
  const payment: PaymentResponse = {
    id: IDS.payment,
    transactionId: IDS.transaction,
    transactionRef: 'TXN-20261217-0001',
    customerId: IDS.customer,
    amount: 2500.0,
    currency: 'INR',
    gatewayReference: 'GW-REF-0001',
    status: 'FAILED',
    failureCode: 'GATEWAY_TIMEOUT',
    failureReason: 'Simulated gateway timeout',
    attemptNumber: 1,
    createdAt: iso(),
    updatedAt: iso(60_000),
    refundedAt: null,
    refundReference: null,
  };
  return {
    refreshTokens: new Map(),
    rotation: 0,
    refreshCalls: 0,
    tokenCalls: 0,
    transactions: [
      makeTransaction(),
      makeTransaction({
        id: IDS.transaction2,
        transactionRef: 'TXN-20261217-0002',
        status: 'CREATED',
        amount: 120.5,
        createdAt: iso(120_000),
        updatedAt: iso(120_000),
      }),
    ],
    events: {
      [IDS.transaction]: [
        {
          eventId: IDS.event,
          eventType: 'TransactionCreated',
          occurredAt: iso(),
          publishedAt: iso(1000),
          payload: { transactionId: IDS.transaction, amount: '2500.00' },
        },
      ],
      [IDS.transaction2]: [
        {
          eventId: 'ffffffff-ffff-4fff-8fff-ffffffffffff',
          eventType: 'TransactionCreated',
          occurredAt: iso(120_000),
          publishedAt: null,
          payload: { transactionId: IDS.transaction2, amount: '120.50' },
        },
      ],
    },
    usedIdempotencyKeys: new Map(),
    payment: {
      payment,
      attempts: [
        {
          attemptNumber: 1,
          status: 'FAILED',
          attemptedAt: iso(60_000),
          requestPayload: { amount: '2500.00' },
          responsePayload: { status: 'FAILED', failureCode: 'GATEWAY_TIMEOUT' },
        },
      ],
    },
    batch,
    findings,
    results,
    exceptions: [
      makeException(),
      makeException({
        id: IDS.exception2,
        transactionReference: 'TXN-20261217-0002',
        matchStatus: 'MISSING_IN_SETTLEMENT',
        severity: 'MEDIUM',
        category: 'MISSING_IN_SETTLEMENT',
        expectedAmount: 120.5,
        actualAmount: null,
        mismatchReason: 'No settlement record found',
        createdAt: iso(60_000),
      }),
    ],
    notifications: [
      {
        id: IDS.notification,
        eventId: IDS.event,
        exceptionId: IDS.exception,
        transactionReference: 'TXN-20261217-0001',
        channel: 'EMAIL',
        recipient: 'ops@example.test',
        subject: 'High severity exception opened',
        body: 'A high severity exception was opened for TXN-20261217-0001.',
        status: 'SENT',
        attempts: 1,
        lastError: null,
        createdAt: iso(),
        sentAt: iso(2000),
      },
      {
        id: '12121212-1212-4121-8121-121212121212',
        eventId: 'ffffffff-ffff-4fff-8fff-ffffffffffff',
        exceptionId: IDS.exception2,
        transactionReference: null,
        channel: 'WEBHOOK',
        recipient: null,
        subject: null,
        body: 'Webhook delivery failed.',
        status: 'FAILED',
        attempts: 3,
        lastError: 'Connection refused',
        createdAt: iso(60_000),
        sentAt: null,
      },
    ],
    searches: [
      {
        chunkId: IDS.chunk,
        documentName: 'amount-mismatch-runbook.md',
        documentType: 'RUNBOOK',
        chunkContent: 'Check the settlement file amount against the internal transaction amount.',
        similarity: 0.91,
      },
    ],
    investigations: new Map(),
    requeueCalls: [],
    replayCalls: [],
    rebuildCalls: 0,
  };
}

export let mockState: MockState = createMockState();

export function resetMockData(): void {
  mockState = createMockState();
}

export function issueTokens(username: string, roles: string[]): TokenResponse {
  const rotation = ++mockState.rotation;
  const nowSeconds = Math.floor(Date.now() / 1000);
  const accessToken = makeFakeToken({
    sub: username,
    roles,
    token_use: 'access',
    iss: 'finflow-test',
    iat: nowSeconds,
    exp: nowSeconds + 900,
    jti: `test-access-${rotation}`,
  });
  const refreshToken = `test-refresh-${username}-${rotation}`;
  mockState.refreshTokens.set(refreshToken, { username, roles });
  return { accessToken, refreshToken, tokenType: 'Bearer', expiresIn: 900, roles };
}

export const fixtureInsights = (days = 7): ExceptionInsightsResponse => ({
  generatedAt: iso(),
  windowDays: days,
  from: iso(-days * 86_400_000),
  to: iso(),
  openTotal: 2,
  openBySeverity: { HIGH: 1, MEDIUM: 1, LOW: 0 },
  openByCategory: { AMOUNT_MISMATCH: 1, MISSING_IN_SETTLEMENT: 1 },
  openedThisWindowByCategory: { AMOUNT_MISMATCH: 1, MISSING_IN_SETTLEMENT: 1 },
  openedPreviousWindowByCategory: { AMOUNT_MISMATCH: 2, MISSING_IN_SETTLEMENT: 0 },
  categoryChange: { AMOUNT_MISMATCH: -1, MISSING_IN_SETTLEMENT: 1 },
  oldestOpenAt: iso(),
});
