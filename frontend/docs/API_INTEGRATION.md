# API Integration

Date: 2026-12-17. Source of truth: backend controllers, DTOs, security configs and OpenAPI
annotations. The base URL comes from `VITE_API_BASE_URL` (local `http://localhost:8080`); all paths
below are relative to it and start with `/api/v1`. The browser calls only the gateway. Do not call
service ports directly.

Related: [BACKEND_ANALYSIS.md](BACKEND_ANALYSIS.md) lists gaps and inconsistencies found between
docs and code. The TypeScript types below follow the actual DTOs, not the stale doc lines.

## 1. Transport conventions

- JSON requests use `Content-Type: application/json`; uploads use `multipart/form-data` (do not set
  the boundary header manually).
- Auth: `Authorization: Bearer <accessToken>` on every endpoint except `/api/v1/auth/token` and
  `/api/v1/auth/refresh` (logout accepts an optional bearer). Errors `401`/`403` are JSON with the
  shared error shape.
- Response headers read by the UI: `X-Correlation-Id` (all gateway responses) and `Retry-After` (429).
- Request headers the UI may send: `Authorization`, `Content-Type`, `Idempotency-Key`,
  `X-Correlation-Id` (CORS-allowed list). The gateway reuses a supplied correlation id of up to 128
  characters or generates one. Do not send sensitive data in headers.
- Allowed CORS methods: `GET`, `POST`, `PATCH`, `OPTIONS`. No `PUT`/`DELETE` endpoints exist.
- Timeouts: normal requests 15 s; AI investigation 30 s (backend model budget is 20 s; see
  `AiProperties.chatTimeout`); uploads 60 s. No automatic retry of mutations; one token-refresh
  replay on `401` only (see [SECURITY.md](SECURITY.md)).

## 2. Shared TypeScript contracts

```ts
export type Uuid = string; // UUID string
export type Instant = string; // ISO-8601 instant, e.g. 2026-12-17T10:15:00Z
export type LocalDate = string; // YYYY-MM-DD
export type Role = 'OPERATOR' | 'ADMIN' | 'SERVICE';

export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface FieldViolation {
  field: string;
  message: string;
}

export interface ApiErrorResponse {
  timestamp: Instant;
  status: number;
  error: string;
  message: string;
  path: string;
  fieldErrors: FieldViolation[];
}
```

**Pagination note:** the actual `PageResponse` uses `items`, `page`, `size`, `totalElements`,
`totalPages` (not Spring's `content`/`number`). Query params are `page` (0-based) and `size`
(default 20, max 100). Lists are newest first; there is no `sort` query parameter.

### Error handling map

| HTTP | UI handling |
|---|---|
| 400 | Join `fieldErrors` onto matching form fields (`field` -> input name); show `message` for general validation/CSV/PDF errors |
| 401 | Attempt single-flight refresh for non-auth endpoints, replay once; otherwise clear session and go to login |
| 403 | Show permission alert; do not retry; hide action that is not allowed |
| 404 | Show not-found state; on entity pages link back to the list |
| 409 | Show conflict message, refetch affected detail/list; user reviews before retrying |
| 429 | Show message and wait `Retry-After` seconds (parse header; default 60); disable submit until ready; no auto-retry |
| 503 | Show service-unavailable message; for payment retry explain nothing was charged; for refresh/logout explain revocation store unavailable |
| 500 / network / timeout | Show friendly message + correlation id; offer manual Retry; no automatic write retry |

## 3. Authentication API

```ts
export interface TokenRequest {
  username: string; // required <= 100
  password: string; // required <= 200
}

export interface TokenResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: 'Bearer';
  expiresIn: number; // access token lifetime in seconds, default 900
  roles: string[]; // e.g. ["OPERATOR"] or ["ADMIN"]
}

export interface RefreshRequest { refreshToken: string; } // required <= 4096
export interface LogoutRequest { refreshToken?: string; } // <= 4096
```

| Method | Path | Request | Response | Notes |
|---|---|---|---|---|
| POST | `/api/v1/auth/token` | `TokenRequest` | `200 TokenResponse` | Invalid credentials -> `401` `Invalid username or password`; validation -> `400` fieldErrors |
| POST | `/api/v1/auth/refresh` | `RefreshRequest` | `200 TokenResponse` | Old refresh token works once; reuse/invalid -> `401`; Redis down -> `503` `Revocation store is unavailable; retry later` |
| POST | `/api/v1/auth/logout` | optional bearer + optional `LogoutRequest` | `204` no body | Revokes presented access token (if valid) and refresh token (if present); expired/unknown ignored; Redis down -> `503` |

Implementation notes:
- Session stores `accessToken` only in memory. `refreshToken` goes to `sessionStorage` under
  `finflow.auth.refresh_token`; roles/username/expiresAt in memory (derived from response/JWT).
- Refresh is single-flight: concurrent `401`s wait on one refresh promise and then replay each
  original request once. Never refresh on `401` from `/api/v1/auth/token`,
  `/api/v1/auth/refresh`, or `/api/v1/auth/logout`.
- On app bootstrap, if `sessionStorage` has a refresh token, call refresh before rendering protected
  routes; if it returns `401`, clear and show login; if `503`, show login with retry notice? Keep
  the token but show a retry banner or clear per policy in `SECURITY.md` (prefer clear local
  session on 401; on 503 show login with "session store unavailable; try again" and keep token in
  sessionStorage until retry? Decide in M4: do not loop refresh requests automatically).
- Logout always clears local state in `finally`, even when the request fails; show non-blocking
  warning if server revocation could not be confirmed.

## 4. Transaction API

```ts
export type TransactionStatus = 'CREATED' | 'PROCESSING' | 'SUCCESS' | 'FAILED' | 'CANCELLED';

export interface CreateTransactionRequest {
  customerId: Uuid; // required
  amount: number; // JSON number; backend BigDecimal > 0, max 17 int digits + 2 decimals
  currency: string; // ^[A-Z]{3}$
  paymentMethod: string; // ^[A-Z][A-Z_]{1,29}$
}

export interface TransactionResponse {
  id: Uuid;
  transactionRef: string;
  customerId: Uuid;
  amount: number;
  currency: string;
  status: TransactionStatus;
  paymentMethod: string;
  createdAt: Instant;
  updatedAt: Instant;
  refundedAt: Instant | null;
}

export interface TransactionEventResponse {
  eventId: Uuid;
  eventType: string;
  occurredAt: Instant;
  publishedAt: Instant | null; // null = not yet accepted by Kafka
  payload: unknown; // JSON value from outbox
}

export interface TransactionListQuery {
  status?: TransactionStatus;
  customerId?: Uuid;
  createdFrom?: Instant; // ISO date-time, e.g. 2026-12-17T00:00:00Z
  createdTo?: Instant;
  page?: number; // >= 0, default 0
  size?: number; // 1..100, default 20
}
```

| Method | Path | Request | Response |
|---|---|---|---|
| POST | `/api/v1/transactions` | Header `Idempotency-Key` (required, not blank, <=100); body `CreateTransactionRequest` | `201` new or `200` replay: `TransactionResponse` |
| GET | `/api/v1/transactions/{id}` | path UUID | `200 TransactionResponse` |
| GET | `/api/v1/transactions` | query `TransactionListQuery` | `200 PageResponse<TransactionResponse>` |
| GET | `/api/v1/transactions/{id}/events` | path UUID | `200 TransactionEventResponse[]` oldest first |
| POST | `/api/v1/transactions/{id}/cancel` | path UUID, no body | `200 TransactionResponse`; `409` for other statuses |
| POST | `/api/v1/transactions/{id}/refund` | path UUID, no body | `200 TransactionResponse`; `409` unless `SUCCESS` |
| POST | `/api/v1/admin/outbox/transactions/requeue` | `{ eventIds: Uuid[] }` 1..100 | `200 { requested, requeued, notFailed, notFound }` (ADMIN) |
| POST | `/api/v1/admin/dlt/payment-events/replay` | optional `{ maxRecords?: 1..1000 }` | `200 DltReplayResponse` (ADMIN) |

Behavior:
- Idempotency key is unique per `(customerId, key)`. Generate once per submit intent; reuse after
  network failure; replace after success/reset. Do not regenerate on every render.
- `cancel` is valid for `CREATED` and `PROCESSING`; a `PROCESSING` payment that later settles is
  compensated by the saga. `refund` is valid only for `SUCCESS`; transaction becomes `CANCELLED` and
  `refundedAt` is set when the gateway confirms.
- Events are oldest first; `publishedAt: null` means the outbox row is waiting for Kafka.
- **Money precision (gap G6):** REST DTOs serialize `BigDecimal` as JSON numbers, unlike event
  payloads which use strings. **Live check 2026-12-17 UTC:** a created transaction returned a JSON
  number and displayed as `INR 2,500.00`; the UI's `formatMoney` keeps decimal strings exact with
  BigInt grouping and does not do arithmetic. The backend gap (REST emits numbers, not strings)
  remains. Do not use floating-point arithmetic for money. Display amounts with the returned
  currency; do not compute new totals in the UI.

## 5. Payment API

```ts
export type PaymentStatus = 'PENDING' | 'SUCCEEDED' | 'FAILED' | 'REFUNDED';
export type PaymentAttemptStatus = 'SUCCEEDED' | 'FAILED';

export interface PaymentResponse {
  id: Uuid;
  transactionId: Uuid;
  transactionRef: string;
  customerId: Uuid;
  amount: number;
  currency: string;
  gatewayReference: string;
  status: PaymentStatus;
  failureCode: string | null;
  failureReason: string | null;
  attemptNumber: number;
  createdAt: Instant;
  updatedAt: Instant;
  refundedAt: Instant | null;
  refundReference: string | null;
}

export interface PaymentAttemptResponse {
  attemptNumber: number;
  status: PaymentAttemptStatus;
  attemptedAt: Instant;
  requestPayload: unknown | null;
  responsePayload: unknown | null;
}

export interface PaymentDetailsResponse {
  payment: PaymentResponse;
  attempts: PaymentAttemptResponse[];
}
```

| Method | Path | Request | Response |
|---|---|---|---|
| GET | `/api/v1/payments/{id}` | path UUID | `200 PaymentDetailsResponse` |
| POST | `/api/v1/payments/{id}/retry` | path UUID, no body | `200 PaymentResponse`; `409` if `SUCCEEDED`/`REFUNDED` or budget spent; `503` if circuit open |
| POST | `/api/v1/payments/process` | `{ transactionId, transactionRef<=50, customerId, amount, currency }` | `201 PaymentResponse`; returns existing payment for the transaction |
| POST | `/api/v1/payments/webhooks` | `{ gatewayReference<=64, status 'SUCCEEDED'|'FAILED', failureCode?, failureReason? }` | `200 PaymentResponse` — **internal; UI never calls this** |
| POST | `/api/v1/admin/outbox/payments/requeue` | `{ eventIds: Uuid[] }` 1..100 | `200` requeue response (ADMIN) |
| POST | `/api/v1/admin/dlt/replay` | optional `{ maxRecords?: 1..1000 }` | `200 DltReplayResponse` (ADMIN; replays `transaction-events.DLT`) |

Behavior and limits:
- No list endpoint. `/payments` is a lookup page by UUID; transaction response has no payment id.
- Retry on `PENDING` is the recovery path for a payment parked by a dead-lettered event and is not
  budget-bounded; retry on `FAILED` is bounded by the backend attempt budget. `503` means the
  circuit is open and the gateway was not called: payment stays `PENDING`, nothing charged.
- The manual `/payments/process` endpoint exists but the UI must not call it to discover a payment
  because it is a write endpoint with side effects; request a lookup/list endpoint (gap G2).

## 6. Reconciliation API

```ts
export type BatchStatus = 'RECEIVED' | 'COMPLETED';
export type MatchStatus =
  | 'MATCHED' | 'AMOUNT_MISMATCH' | 'MISSING_INTERNAL' | 'MISSING_IN_SETTLEMENT'
  | 'DUPLICATE_SETTLEMENT' | 'PENDING_TRANSACTION' | 'PENDING_SETTLEMENT';
export type ExceptionSeverity = 'LOW' | 'MEDIUM' | 'HIGH';
export type ExceptionStatus = 'OPEN' | 'RESOLVED' | 'IGNORED';

export interface SettlementBatchResponse {
  id: Uuid;
  batchReference: string;
  source: string;
  businessDate: LocalDate;
  fileChecksum: string;
  totalRecords: number;
  matchedRecords: number;
  unmatchedRecords: number;
  status: BatchStatus;
  createdAt: Instant;
  completedAt: Instant | null;
}

export interface ReconciliationSummaryResponse {
  batchId: Uuid;
  batchReference: string;
  status: BatchStatus;
  totalRecords: number;
  matchedRecords: number;
  unmatchedRecords: number;
  exceptionsCreated: number;
  findingsByStatus: Record<string, number>;
  completedAt: Instant | null;
}

export interface ReconciliationResultResponse {
  id: Uuid;
  transactionReference: string;
  settlementRecordId: Uuid | null;
  matchStatus: MatchStatus;
  mismatchReason: string | null;
  expectedAmount: number | null;
  actualAmount: number | null;
  createdAt: Instant;
}

export interface BatchResultsResponse {
  batch: SettlementBatchResponse;
  findingsByStatus: Record<string, number>;
  results: PageResponse<ReconciliationResultResponse>;
}

export interface ExceptionResponse {
  id: Uuid;
  batchId: Uuid;
  reconciliationResultId: Uuid;
  transactionReference: string;
  matchStatus: MatchStatus;
  expectedAmount: number | null;
  actualAmount: number | null;
  mismatchReason: string | null;
  severity: ExceptionSeverity;
  category: string;
  status: ExceptionStatus;
  assignedTo: string | null;
  resolutionNotes: string | null;
  resolvedBy: string | null;
  createdAt: Instant;
  resolvedAt: Instant | null;
}

export interface ExceptionInsightsResponse {
  generatedAt: Instant;
  windowDays: number;
  from: Instant;
  to: Instant;
  openTotal: number;
  openBySeverity: Record<string, number>;
  openByCategory: Record<string, number>;
  openedThisWindowByCategory: Record<string, number>;
  openedPreviousWindowByCategory: Record<string, number>;
  categoryChange: Record<string, number>;
  oldestOpenAt: Instant | null;
}
```

| Method | Path | Request | Response |
|---|---|---|---|
| POST | `/api/v1/settlements/upload` | multipart `file` (CSV), `source` (`^[A-Z][A-Z_]{1,29}$`), `businessDate` (`YYYY-MM-DD`) | `201` new batch or `200` existing identical batch: `SettlementBatchResponse`; `400` for invalid file/rows (message names line numbers) |
| POST | `/api/v1/reconciliation/run` | `{ batchId: Uuid }` | `200 ReconciliationSummaryResponse`; idempotent (completed batch returns stored summary) |
| GET | `/api/v1/reconciliation/batches/{id}` | path UUID; query `matchStatus?`, `page?`, `size?` | `200 BatchResultsResponse` |
| GET | `/api/v1/reconciliation/exceptions` | query `status?`, `severity?`, `category? <=40`, `batchId?`, `page?`, `size?` | `200 PageResponse<ExceptionResponse>` |
| GET | `/api/v1/reconciliation/exceptions/insights` | query `days` 1..90 default 7 | `200 ExceptionInsightsResponse` |
| GET | `/api/v1/reconciliation/exceptions/{id}` | path UUID | `200 ExceptionResponse` |
| PATCH | `/api/v1/reconciliation/exceptions/{id}` | `{ resolutionNotes: string }` required, trimmed, <=1000 | `200 ExceptionResponse`; `409` unless `OPEN` |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/assignment` | `{ assignedTo?: string | null }` <=100; blank/null unassigns | `200 ExceptionResponse`; `409` on closed exception |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/ignore` | `{ resolutionNotes: string }` required, trimmed, <=1000 | `200 ExceptionResponse`; `409` unless `OPEN` |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/reopen` | `{ reason: string }` required, trimmed, <=1000 | `200 ExceptionResponse`; `409` when already `OPEN` |
| POST | `/api/v1/admin/projection/rebuild` | no body | `200 { rebuildId: Uuid, eventsApplied: number, failedEvents: number, status: string }` (ADMIN) |
| POST | `/api/v1/admin/outbox/reconciliation/requeue` | `{ eventIds: Uuid[] }` 1..100 | `200` requeue response (ADMIN) |
| POST | `/api/v1/admin/dlt/transaction-events/replay` | optional `{ maxRecords?: 1..1000 }` | `200 DltReplayResponse` (ADMIN; replays `transaction-events.DLT`) |

CSV and matching notes:
- File limits from config: `SETTLEMENT_MAX_FILE_SIZE` default 5 MB. All-or-nothing validation; bad
  rows reject the entire upload with line numbers in `message`; client shows this text.
- CSV columns (header optional, any order with header; canonical order otherwise):
  `external_reference,transaction_reference,amount,currency,settlement_status` with status
  `SETTLED`/`PENDING`; RFC 4180 quoting (commas, newlines, doubled quotes); positive amount up to
  two decimals; 3 uppercase currency letters.
- Batch id is known from upload or user lookup; no batch list endpoint (gap G3). Store recent
  uploaded/looked-up batches in localStorage per browser as a convenience only.
- `run` result includes `exceptionsCreated` (0 when already completed). `BatchResultsResponse`
  does not include `exceptionsCreated`; do not fabricate it on a revisit.
- Exceptions: all actions are one-shot and `409` on state conflict. `resolvedBy` comes from the
  token subject. Reopen clears visible resolution fields; the audit row is not exposed by API.
- Projection rebuild `status` is expected to be `STARTED | COMPLETED | FAILED`. **Live check
  2026-12-17 UTC:** the endpoint returned `COMPLETED` for 27,097 events with 0 failed (gap G17
  confirmed). `failedEvents > 0` means failure; show error and audit id. The rebuild can take tens
  of seconds on a large event store, so the UI uses a 180 s timeout and a timeout-specific warning
  that the backend may still finish.

## 7. Notification API

```ts
export type NotificationStatus = 'PENDING' | 'SENT' | 'FAILED';
export type NotificationChannel = 'EMAIL' | 'WEBHOOK';

export interface NotificationResponse {
  id: Uuid;
  eventId: Uuid;
  exceptionId: Uuid;
  transactionReference: string | null;
  channel: NotificationChannel;
  recipient: string | null;
  subject: string | null;
  body: string;
  status: NotificationStatus;
  attempts: number;
  lastError: string | null;
  createdAt: Instant;
  sentAt: Instant | null;
}
```

| Method | Path | Request | Response |
|---|---|---|---|
| GET | `/api/v1/notifications` | query `status?`, `page?`, `size?` | `200 PageResponse<NotificationResponse>` newest first |
| GET | `/api/v1/notifications/{id}` | path UUID | `200 NotificationResponse` |
| POST | `/api/v1/admin/dlt/reconciliation-events/replay` | optional `{ maxRecords?: 1..1000 }` | `200 DltReplayResponse` (ADMIN; replays `reconciliation-events.DLT`) |

Read-only; there is no send/edit endpoint and no filter by exception/transaction. `recipient`,
`subject`, `transactionReference` may be null depending on the event; render "—" for null. `body`
and `lastError` are displayed as plain text.

## 8. AI assistant API

```ts
export interface InvestigationRequest {
  exceptionId: Uuid; // required
  question: string; // required, non-blank, <= 1000
}

export interface InvestigationResponse {
  investigationId: Uuid;
  exceptionId: Uuid;
  category: string;
  summary: string;
  possibleCauses: string[];
  recommendedActions: string[];
  sources: string[];
  degraded: boolean;
  cached: boolean;
  modelName: string;
  createdAt: Instant;
}

export interface QuestionRequest {
  question: string; // required, <= 500
  days?: number | null; // backend clamps to 1..90, default 7
}

export interface ExceptionInsights { /* same shape as ExceptionInsightsResponse in section 6 */ }

export interface QuestionResponse {
  answer: string;
  generatedBy: string; // typically "deterministic-reconciliation-facts"
  insights: ExceptionInsights;
}

export interface KnowledgeSearchRequest {
  query: string; // required <= 500
  topK?: number; // 1..20
  documentType?: string; // <= 50
}

export interface SearchHit {
  chunkId: Uuid;
  documentName: string;
  documentType: string;
  chunkContent: string;
  similarity: number; // cosine similarity returned by backend (0..1 range typical; display raw)
}

export interface KnowledgeSearchResponse {
  query: string;
  results: SearchHit[];
}

export interface KnowledgeUploadResponse {
  documentId: Uuid;
  documentName: string;
  documentType: string;
  allowedRoles: string[];
  chunks: number;
  characters: number;
  createdAt: Instant;
}
```

| Method | Path | Request | Response |
|---|---|---|---|
| POST | `/api/v1/ai/investigations` | `InvestigationRequest` | `201 InvestigationResponse`; `404` unknown exception; `400` validation; slow; degraded fallback is still `201` with `degraded: true` |
| GET | `/api/v1/ai/investigations/{id}` | path UUID | `200 InvestigationResponse`; no list endpoint |
| POST | `/api/v1/ai/questions` | `QuestionRequest` | `200 QuestionResponse`; deterministic for three keyword intents (similar/historical, increase/category week, high/unresolved/summarize), else general summary |
| POST | `/api/v1/ai/knowledge/search` | `KnowledgeSearchRequest` | `200 KnowledgeSearchResponse`; role-filtered results |
| POST | `/api/v1/ai/knowledge/upload` | multipart `file` (`.md/.markdown/.txt/.pdf`, max 2 MB default), `documentType?` default `RUNBOOK` (`^[A-Z][A-Z_]{1,29}$`), `documentName? <=200`, `roles?` comma-separated `OPERATOR`,`ADMIN` (default both) | `201 KnowledgeUploadResponse`; `409` duplicate document name; `400` invalid file/PDF/no text `fieldErrors` or message |

AI UX rules:
- **No `verifiedFacts` in `InvestigationResponse`.** Load facts from
  `GET /api/v1/reconciliation/exceptions/{id}` and render them in the separate verified facts card.
- Show `degraded` banner prominently; show `cached` badge; show `modelName` and `createdAt`;
  sources are always listed (may be empty: say "No runbook sources retrieved").
- Treat answer text as plain text (never raw HTML). Model text is hypotheses, not confirmed facts.
- Slow call: client timeout 30 s; progress hint after 5 s; manual retry only; no auto retry.
- Known measured latency (documented backend): median 13.88 s end to end over nine calls
  sequentially (`docs/performance/ai-2026-12-14.md`); under 2/4/8 concurrent calls one call got
  the model answer and the rest fell back at the 20 s timeout (`docs/performance/ai-concurrency-2026-12-17.md`).
  UI must not assume instant/always-model answers.
- Question `days` select limited to 1..90 (UI offers 7/30/90) even though the backend clamps
  invalid values; `QuestionRequest.days` has no Bean Validation annotation on the DTO.
- Knowledge upload description in OpenAPI says Markdown/plain text only, but PDF is supported
  (ADR 0020) and `application.yml` sets `AI_MAX_FILE_SIZE=2MB`; UI accepts PDF and shows file
  validation error message from server.
- Role-filtering: documents uploaded with `roles=ADMIN` are not returned to operator searches or
  investigation sources; UI shows what backend returns; no client filtering needed.

## 9. Admin shared contracts

```ts
export interface OutboxRequeueRequest { eventIds: Uuid[]; } // 1..100 non-null UUIDs
export interface OutboxRequeueResponse {
  requested: number;
  requeued: number;
  notFailed: number;
  notFound: number;
}

export interface ReplayRequest { maxRecords?: number | null; } // 1..1000, default 100
export interface DltReplayResponse {
  sourceTopic: string;
  dltTopic: string;
  requested: number;
  replayed: number;
  failed: number;
}

export interface ProjectionRebuildResponse {
  rebuildId: Uuid;
  eventsApplied: number;
  failedEvents: number;
  status: 'STARTED' | 'COMPLETED' | 'FAILED' | string; // verify exact enum at M5
}
```

| Admin action | Endpoint | Source topic / scope |
|---|---|---|
| Requeue transaction outbox | `POST /api/v1/admin/outbox/transactions/requeue` | transaction-service outbox |
| Requeue payment outbox | `POST /api/v1/admin/outbox/payments/requeue` | payment-service outbox |
| Requeue reconciliation outbox | `POST /api/v1/admin/outbox/reconciliation/requeue` | reconciliation-service outbox |
| DLT replay payment consumer | `POST /api/v1/admin/dlt/replay` | `transaction-events.DLT` (payment-service) |
| DLT replay transaction consumer | `POST /api/v1/admin/dlt/payment-events/replay` | `payment-events.DLT` (transaction-service) |
| DLT replay reconciliation consumer | `POST /api/v1/admin/dlt/transaction-events/replay` | `transaction-events.DLT` (reconciliation-service) |
| DLT replay notification consumer | `POST /api/v1/admin/dlt/reconciliation-events/replay` | `reconciliation-events.DLT` (notification-service) |
| Projection rebuild | `POST /api/v1/admin/projection/rebuild` | reconciliation `internal_transactions` |

All admin endpoints require `ADMIN`; every call is audited. UI confirms before sending, shows
returned counts, and never automatically retries. Replay is idempotent on business state because
consumers dedupe by event id. Outbox requeue only changes terminal `FAILED` rows; other ids are
counted in `notFailed`/`notFound`.

## 10. Role matrix (actual backend security)

| Endpoint group | OPERATOR | ADMIN | SERVICE |
|---|---|---|---|
| `/api/v1/auth/token`, `/refresh`, `/logout` | public | public | public |
| `/api/v1/transactions/**` | yes | yes | yes |
| `/api/v1/payments/**` | yes | yes | yes |
| `/api/v1/settlements/**`, `/api/v1/reconciliation/run` | yes | yes | no (`POST` only O/A) |
| `/api/v1/reconciliation/exceptions` GET | yes | yes | yes |
| `/api/v1/reconciliation/exceptions/**` PATCH | yes | yes | no |
| `/api/v1/notifications/**` GET | yes | yes | yes |
| `/api/v1/ai/**` | yes | yes | no |
| `/api/v1/ai/knowledge/upload` | no | yes | no |
| `/api/v1/admin/**` | no | yes | no |

UI nav and buttons: OPERATOR sees all except Knowledge upload and Admin operations; ADMIN sees all.
Client checks are UI only; backend enforces. Note payment webhook security allows O/A/S in code
despite docs saying SERVICE; UI never calls it.

## 11. Contract testing and drift

- MSW handlers in tests must copy the exact shapes above (`PageResponse.items`, nulleable fields,
  `fieldErrors`). A schema unit test validates Zod schemas against fixture objects.
- At M3/M5 against a live local backend, run a contract checklist: login/refresh/logout, paged
  transaction search with filters, create transaction `201`+replay `200`, payment detail/retry,
  settlement upload/run/batch results, exception actions, notification list/detail, AI
  investigation (degraded allowed), questions, knowledge search/upload (ADMIN), admin requeue/replay/
  rebuild. Record only observed results in docs when done. No frontend doc may claim these passed
  before they are actually run.
- **Live check 2026-12-17 UTC (Compose stack):** 17 browser steps passed with 0 console/page errors.
  Observed: login, refresh after reload, logout; transaction create and settlement; refund; payment
  lookup with attempts; settlement upload, run, batch filter and results; exception
  assign/resolve/reopen/ignore/reopen; notification list/detail/link; AI investigation (one cold-model
  degraded fallback, then a model answer); deterministic question; knowledge upload and live vector
  search; admin DLT replay and projection rebuild (`COMPLETED`, 27,097 events, 0 failed). Not rechecked
  live: transaction idempotency replay `200`, payment retry, valid outbox requeue, 429 handling.
- When backend DTOs change, update `types` in feature folders, fixtures, MSW handlers and this doc
  in the same change.
