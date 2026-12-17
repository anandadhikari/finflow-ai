# Backend Analysis (M0)

Date: 2026-12-17. Basis: backend source code, `docs/api/README.md`, `docs/architecture/README.md`,
ADRs 0001–0030, root `README.md`, controllers, DTOs, security configs and entity enums. Findings
below come from the implementation. Where a document disagrees with the code, the code wins and
the disagreement is listed as a gap.

## 1. System summary

FinFlow AI has six Spring Boot services behind an API gateway:

| Service | Host port (local) | Responsibility | Frontend relevance |
|---|---:|---|---|
| `api-gateway` | 8080 | Login, refresh, logout, JWT checks, rate limit, CORS, routing | The only API origin. Auth and all routing enter here. |
| `transaction-service` | 8081 | Transactions, idempotency, outbox history, cancel/refund | Core screen: transaction list, create, detail and actions. |
| `payment-service` | 8082 | Simulated gateway, payment attempts, retry | Payment detail by id and retry. No list endpoint. |
| `reconciliation-service` | 8083 | Settlement upload, matching, batches, exceptions, insights | Settlement upload, batch results, exception work queue and insights. |
| `notification-service` | 8085 (not in the docs table) | Delivery history from reconciliation events | Read-only notification history. |
| `ai-assistant-service` | 8084 | Investigation, aggregate questions, knowledge search/upload | AI panel on exceptions, insights questions and admin knowledge upload. |

Infrastructure (not called by the browser): PostgreSQL 16 + pgvector, Kafka, Redis (rate limit and
revoked token ids), Ollama (optional model server). Cross-service work uses Kafka and the
transactional outbox; the browser never calls backend services directly except through the gateway.

## 2. Authentication and authorization contract

- **Login:** `POST /api/v1/auth/token` with `{"username","password"}` -> `200` with
  `{ accessToken, refreshToken, tokenType: "Bearer", expiresIn, roles: string[] }`.
  `expiresIn` is seconds (default `900`). Invalid credentials return the same `401`
  (`Invalid username or password`).
- **Refresh:** `POST /api/v1/auth/refresh` with `{"refreshToken"}` -> `200` with a new pair; the old
  refresh token works once (`401` on reuse). Refresh rotates the pair.
- **Logout:** `POST /api/v1/auth/logout` with optional `Authorization` header and optional
  `{"refreshToken"}` body -> `204`. It revokes the presented pair. Repeating it is safe.
- **Failure:** refresh and logout return `503` (`Revocation store is unavailable; retry later`) when
  Redis is down. Login still works without Redis.
- **Tokens:** RS256 JWTs carrying `sub`, `iss`, `roles`, `token_use` (`access`/`refresh`), `iat`,
  `exp`, `jti`. Refresh tokens are rejected as bearer tokens. Access tokens live 15 minutes,
  refresh tokens 8 hours by default. Logout revokes one pair, not every session.
- **Roles:** `OPERATOR`, `ADMIN`, `SERVICE`. The UI uses only `OPERATOR` and `ADMIN`.
  `SERVICE` is for internal service calls.
- **Enforcement:** the gateway revokes access tokens by `jti` in Redis, and every service checks the
  JWT signature, issuer, expiry, `token_use` and role rules. The UI cannot grant access; it only
  hides or shows controls.
- **CORS:** gateway allows the dev origin `http://localhost:5173` by default (`CORS_ALLOWED_ORIGINS`
  configures others). Methods allowed: `GET, POST, PATCH, OPTIONS`. Request headers allowed:
  `Authorization, Content-Type, Idempotency-Key, X-Correlation-Id`. Exposed response headers:
  `Retry-After, X-Correlation-Id`. Credentials (cookies) are not allowed. Preflight requests do not
  count toward the rate limit.
- **Rate limit:** default 60 requests per caller per minute. The caller is the token subject when
  authenticated, otherwise the remote address. Over the limit returns `429` with the shared error
  body and `Retry-After: 60`.
- **Identity:** there is no `/me` endpoint and no user directory API. Display the username from the
  submitted username and/or the token `sub`, and roles from the token response.

## 3. Error contract

Every failure, including filter-chain `401`/`403` (`SecurityErrorWriter`), uses:

```json
{
  "timestamp": "2026-12-17T10:15:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Transaction has already been cancelled",
  "path": "/api/v1/transactions/1f0c.../cancel",
  "fieldErrors": [{ "field": "amount", "message": "amount must be greater than zero" }]
}
```

Statuses the UI must handle: `400` validation/malformed request or CSV, `401` missing/expired/revoked
or invalid token, `403` role denied, `404` unknown id/path, `409` state/idempotency/duplicate-name
or concurrent-update conflict, `429` rate limit, `503` database unavailable, Redis unavailable for
refresh/logout, or payment circuit open, `500` unexpected. `X-Correlation-Id` is present on gateway
responses and can be copied for support.

## 4. Pagination contract (actual code)

List endpoints return a custom `PageResponse<T>`:

```json
{ "items": [], "page": 0, "size": 20, "totalElements": 0, "totalPages": 0 }
```

Query parameters are `page` (0-based, minimum 0) and `size` (default 20, max 100). The generic
`docs/api/README.md` paragraph that says Spring's `content/number` and a `sort` parameter is wrong
for the implemented endpoints; see gaps. The only list with sorting choice is none: all lists are
newest first by the service. Transaction list has no `sort` query parameter.

## 5. Endpoint inventory

Roles: O = OPERATOR, A = ADMIN, S = SERVICE. "Authenticated" means any valid human role where the
gateway routes it. All paths are called through the gateway base URL.

### 5.1 Auth (gateway)

| Method | Path | Role | Request | Success |
|---|---|---|---|---|
| POST | `/api/v1/auth/token` | public | `{username <=100, password <=200}` | `200` `TokenResponse` |
| POST | `/api/v1/auth/refresh` | public | `{refreshToken <=4096}` | `200` `TokenResponse` |
| POST | `/api/v1/auth/logout` | public | optional bearer + `{refreshToken? <=4096}` | `204` |

### 5.2 Transactions

| Method | Path | Role | Request / query | Success | Notes |
|---|---|---|---|---|---|
| POST | `/api/v1/transactions` | O/A | Header `Idempotency-Key` (required, <=100 chars); body `{customerId UUID, amount >0 scale<=2, currency ^[A-Z]{3}$, paymentMethod ^[A-Z][A-Z_]{1,29}$}` | `201` new, `200` replay | Replay same customer+key returns original. |
| GET | `/api/v1/transactions/{id}` | O/A | UUID path | `200` `TransactionResponse` | |
| GET | `/api/v1/transactions` | O/A | `status`, `customerId`, `createdFrom`, `createdTo` (ISO date-time), `page`, `size` | `200` `PageResponse<TransactionResponse>` | Newest first; filters AND. |
| GET | `/api/v1/transactions/{id}/events` | O/A | UUID path | `200` `TransactionEventResponse[]` | Oldest first. `publishedAt=null` means waiting for Kafka. |
| POST | `/api/v1/transactions/{id}/cancel` | O/A | UUID path, no body | `200` `TransactionResponse` | `CREATED` or `PROCESSING`; else `409`. |
| POST | `/api/v1/transactions/{id}/refund` | O/A | UUID path, no body | `200` `TransactionResponse` | Only `SUCCESS`; moves to `CANCELLED`, sets `refundedAt` when gateway confirms; else `409`. |
| POST | `/api/v1/admin/outbox/transactions/requeue` | A | `{eventIds: UUID[1..100]}` | `200` `{requested,requeued,notFailed,notFound}` | Audited. |
| POST | `/api/v1/admin/dlt/payment-events/replay` | A | optional `{maxRecords: 1..1000}` | `200` `{sourceTopic,dltTopic,requested,replayed,failed}` | Consumes `payment-events.DLT`. |

`TransactionResponse`: `id, transactionRef, customerId, amount, currency, status, paymentMethod,
createdAt, updatedAt, refundedAt`. Statuses: `CREATED, PROCESSING, SUCCESS, FAILED, CANCELLED`.
`TransactionEventResponse`: `eventId, eventType, occurredAt, publishedAt, payload (any JSON)`.

### 5.3 Payments

| Method | Path | Role | Request | Success | Notes |
|---|---|---|---|---|---|
| POST | `/api/v1/payments/process` | O/A | `{transactionId UUID, transactionRef <=50, customerId UUID, amount >0 scale<=2, currency ^[A-Z]{3}$}` | `201` `PaymentResponse` | Normally event-driven; returns existing payment for the transaction instead of charging twice. |
| GET | `/api/v1/payments/{id}` | O/A | UUID path | `200` `PaymentDetailsResponse` | Payment plus attempts. No list endpoint. |
| POST | `/api/v1/payments/{id}/retry` | O/A | UUID path, no body | `200` `PaymentResponse` | `FAILED` bounded by attempt budget; `PENDING` recovery path is not budget-bounded; `SUCCEEDED`/`REFUNDED` -> `409`; open circuit -> `503`. |
| POST | `/api/v1/payments/webhooks` | actual security O/A/S | `{gatewayReference <=64, status SUCCEEDED\|FAILED, failureCode?, failureReason?}` | `200` `PaymentResponse` | Internal simulated callback; UI does not call it. |
| POST | `/api/v1/admin/outbox/payments/requeue` | A | `{eventIds: UUID[1..100]}` | `200` requeue response | Audited. |
| POST | `/api/v1/admin/dlt/replay` | A | optional `{maxRecords: 1..1000}` | `200` DLT response | Replays `transaction-events.DLT`. |

`PaymentResponse`: `id, transactionId, transactionRef, customerId, amount, currency,
gatewayReference, status, failureCode, failureReason, attemptNumber, createdAt, updatedAt,
refundedAt, refundReference`. Statuses: `PENDING, SUCCEEDED, FAILED, REFUNDED`.
`PaymentDetailsResponse`: `{payment, attempts[]}`; each attempt has `attemptNumber, status
(SUCCEEDED|FAILED), attemptedAt, requestPayload, responsePayload`.

### 5.4 Settlements and reconciliation

| Method | Path | Role | Request / query | Success | Notes |
|---|---|---|---|---|---|
| POST | `/api/v1/settlements/upload` | O/A | multipart: `file` (CSV, default max 5 MB), `source` (`^[A-Z][A-Z_]{1,29}$`), `businessDate` (`YYYY-MM-DD`) | `201` new batch, `200` duplicate returns stored batch | Stored batch status `RECEIVED`. All-or-nothing validation; bad rows reject with line numbers. |
| POST | `/api/v1/reconciliation/run` | O/A | `{batchId UUID}` | `200` `ReconciliationSummaryResponse` | Idempotent; completed batch returns stored summary. |
| GET | `/api/v1/reconciliation/batches/{id}` | O/A | `matchStatus?`, `page`, `size` | `200` `BatchResultsResponse` | Batch header, counts by status, paged results. No list of batches. |
| GET | `/api/v1/reconciliation/exceptions` | O/A | `status?`, `severity?`, `category? <=40`, `batchId?`, `page`, `size` | `200` `PageResponse<ExceptionResponse>` | Newest first. |
| GET | `/api/v1/reconciliation/exceptions/insights` | O/A | `days` 1..90, default 7 | `200` `ExceptionInsightsResponse` | Verified aggregate facts. |
| GET | `/api/v1/reconciliation/exceptions/{id}` | O/A | UUID path | `200` `ExceptionResponse` | |
| PATCH | `/api/v1/reconciliation/exceptions/{id}` | O/A | `{resolutionNotes: required <=1000}` | `200` `ExceptionResponse` | Resolves `OPEN` only; `409` otherwise; `resolvedBy` is token subject. |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/assignment` | O/A | `{assignedTo?: string <=100}` | `200` `ExceptionResponse` | Null/blank unassigns; `409` on closed exception. |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/ignore` | O/A | `{resolutionNotes: required <=1000}` | `200` `ExceptionResponse` | `OPEN` only; `409` otherwise. |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/reopen` | O/A | `{reason: required <=1000}` | `200` `ExceptionResponse` | `RESOLVED`/`IGNORED` only; `409` when open. |
| POST | `/api/v1/admin/projection/rebuild` | A | no body | `200` `{rebuildId, eventsApplied, failedEvents, status}` | Audited; status `STARTED`/`COMPLETED`/`FAILED` (see gap note). |
| POST | `/api/v1/admin/outbox/reconciliation/requeue` | A | `{eventIds: UUID[1..100]}` | `200` requeue response | Audited. |
| POST | `/api/v1/admin/dlt/transaction-events/replay` | A | optional `{maxRecords: 1..1000}` | `200` DLT response | Replays `transaction-events.DLT`. |

`SettlementBatchResponse`: `id, batchReference, source, businessDate (YYYY-MM-DD), fileChecksum,
totalRecords, matchedRecords, unmatchedRecords, status (RECEIVED|COMPLETED), createdAt,
completedAt`. `ReconciliationSummaryResponse`: `batchId, batchReference, status, totalRecords,
matchedRecords, unmatchedRecords, exceptionsCreated, findingsByStatus: Record<string, number>,
completedAt`.
`ReconciliationResultResponse`: `id, transactionReference, settlementRecordId?, matchStatus,
mismatchReason, expectedAmount, actualAmount, createdAt`.
`BatchResultsResponse`: `{batch, findingsByStatus, results: PageResponse<ReconciliationResultResponse>}`.
`ExceptionResponse`: `id, batchId, reconciliationResultId, transactionReference, matchStatus,
expectedAmount, actualAmount, mismatchReason, severity, category, status, assignedTo,
resolutionNotes, resolvedBy, createdAt, resolvedAt`.
Match statuses: `MATCHED, AMOUNT_MISMATCH, MISSING_INTERNAL, MISSING_IN_SETTLEMENT,
DUPLICATE_SETTLEMENT, PENDING_TRANSACTION, PENDING_SETTLEMENT`. Severities: `LOW, MEDIUM, HIGH`.
Exception statuses: `OPEN, RESOLVED, IGNORED`.
`ExceptionInsightsResponse`: `generatedAt, windowDays, from, to, openTotal, openBySeverity{},
openByCategory{}, openedThisWindowByCategory{}, openedPreviousWindowByCategory{},
categoryChange{}, oldestOpenAt`.

### 5.5 Notifications

| Method | Path | Role | Request / query | Success |
|---|---|---|---|---|
| GET | `/api/v1/notifications` | O/A | `status?` (`PENDING|SENT|FAILED`), `page`, `size` | `200` `PageResponse<NotificationResponse>` |
| GET | `/api/v1/notifications/{id}` | O/A | UUID path | `200` `NotificationResponse` |
| POST | `/api/v1/admin/dlt/reconciliation-events/replay` | A | optional `{maxRecords: 1..1000}` | `200` DLT response |

`NotificationResponse`: `id, eventId, exceptionId, transactionReference, channel (EMAIL|WEBHOOK),
recipient, subject, body, status, attempts, lastError, createdAt, sentAt`. No send/edit endpoint;
no filter by exception or transaction.

### 5.6 AI assistant

| Method | Path | Role | Request | Success | Notes |
|---|---|---|---|---|---|
| POST | `/api/v1/ai/investigations` | O/A | `{exceptionId UUID, question required <=1000}` | `201` `InvestigationResponse` | Slow (model call up to 20 s timeout); degraded fallback instead of error. |
| GET | `/api/v1/ai/investigations/{id}` | O/A | UUID path | `200` `InvestigationResponse` | No list endpoint. |
| POST | `/api/v1/ai/questions` | O/A | `{question required <=500, days?: number}` | `200` `QuestionResponse` | Days clamps to 1..90, default 7. Deterministic, no model arithmetic. |
| POST | `/api/v1/ai/knowledge/search` | O/A | `{query required <=500, topK?: 1..20, documentType? <=50}` | `200` `{query, results[]}` | Role-filtered retrieval. |
| POST | `/api/v1/ai/knowledge/upload` | A | multipart: `file` (`.md/.markdown/.txt/.pdf`, default max 2 MB), `documentType` default `RUNBOOK` (`^[A-Z][A-Z_]{1,29}$`), `documentName? <=200`, `roles? <=100` (comma-separated `OPERATOR`,`ADMIN`; default both) | `201` `KnowledgeUploadResponse` | Duplicate name `409`. |

`InvestigationResponse`: `investigationId, exceptionId, category, summary, possibleCauses[],
recommendedActions[], sources[], degraded, cached, modelName, createdAt`. **It does not include
`verifiedFacts`** — the UI must load facts from the exception endpoint and show them separately.
`SearchHit`: `chunkId, documentName, documentType, chunkContent, similarity (number 0..1 cosine
similarity as returned by the backend)`. `KnowledgeUploadResponse`: `documentId, documentName,
documentType, allowedRoles[], chunks, characters, createdAt`.

## 6. Frontend capability map

| Backend capability | Screen / component |
|---|---|
| Login / refresh / logout | `/login`; session bootstrap; user menu logout; refresh interceptor |
| Exception insights | Dashboard charts/cards; `/reconciliation/insights` |
| Transactions create/list/detail/events/cancel/refund | `/transactions`, `/transactions/new`, `/transactions/:id` |
| Payments get/retry | `/payments` lookup form, `/payments/:id` |
| Settlement upload/run/batch results | `/reconciliation/settlements`, `/reconciliation/batches/:id` |
| Exception queue/actions/get | `/reconciliation/exceptions`, `/reconciliation/exceptions/:id` |
| AI investigation/questions/knowledge | Exception detail AI panel; `/insights`/`/ai` questions; `/ai/knowledge` |
| Notification history | `/notifications`, `/notifications/:id` |
| Admin outbox/DLT/rebuild | `/admin/operations` (ADMIN only) |
| Health/admin session facts | No dedicated endpoint needed; admin console shows results of actions only |

## 7. Integration gaps and inconsistencies

These come from comparing source and docs. Frontend plans workarounds; none of them hides a missing
backend capability or invents data.

| # | Gap / inconsistency | Evidence | Frontend plan |
|---|---|---|---|
| G1 | Pagination docs say Spring envelope `content/number` and `sort`; actual is `items/page/size/totalElements/totalPages`, no `sort` | `PageResponse` in transaction, reconciliation, notification; controllers | Use actual `items` contract; document in API_INTEGRATION; request doc fix |
| G2 | No payment list or lookup by transaction id; `TransactionResponse` has no `paymentId` | PaymentController has no list; TransactionResponse fields | Payment lookup page by UUID; transaction detail notes payment is event-driven; request `GET /payments?transactionId=` or `paymentId` on transaction |
| G3 | No settlement batch list endpoint | SettlementController has upload only; ReconciliationController needs batch id | Keep recent batch ids in localStorage as convenience; ID lookup form; request `GET /reconciliation/batches` |
| G4 | No knowledge document list, no investigation list, no audit-log listing endpoints | AI controllers; admin requeue/replay/rebuild return results only | Search knowledge by query; show investigation result by id; show action result and audit confirmation text; request list endpoints |
| G5 | `docs/api/README.md` says investigation response separates `verifiedFacts`; DTO has no such field | `InvestigationResponse.java` | Load facts from `GET /reconciliation/exceptions/{id}` and show separately |
| G6 | Money REST fields are JSON numbers; JavaScript cannot represent every `NUMERIC(19,2)` exactly; events use string serialization | `CreateTransactionRequest.amount`, `TransactionResponse.amount` (BigDecimal, no ToStringSerializer); event payloads have it | UI treats amount as a decimal string, sends a JSON number for normal ranges, validates <=17 integer + 2 fraction digits; M3 verifies whether backend accepts decimal strings; request backend serialize REST money as strings for full precision |
| G7 | Generic docs say webhook requires SERVICE; payment security allows O/A/S; docs table omits notification Swagger/8085 | `payment/SecurityConfig.java`, docs/api table | UI does not call webhook and does not show it to operators |
| G8 | AI knowledge upload OpenAPI/doc text says Markdown/plain text only; PDF is supported (2 MB max) | `KnowledgeController` description vs ADR 0020 and `application.yml` | Upload UI accepts `.md, .markdown, .txt, .pdf` up to 2 MB, shows server validation errors |
| G9 | Assignment controller says blank unassigns; ADR 0021 says value required | `AssignExceptionRequest`, `ExceptionController` | UI offers explicit Assign and Unassign actions |
| G10 | ADR 0002 says cancel only from `CREATED`; current API accepts `CREATED` and `PROCESSING` | `TransactionController`, `TransactionStatus` | UI follows API: Cancel enabled for `CREATED` and `PROCESSING`; docs note stale ADR |
| G11 | No optimistic-lock version in API responses; concurrent edits give `409` without version | DTOs have no version field | On `409`, refetch the resource and ask the user to review; no silent retry of financial writes |
| G12 | AI investigation can take ~14 s median (measured 2026-12-14) and fall back under concurrency at 20 s timeout; no streaming | `docs/performance/ai-2026-12-14.md`, `ai-concurrency-2026-12-17.md`, `AiProperties.chatTimeout` | 30 s client timeout, clear loading state, degraded banner with fact-only fallback; never auto-retry a timed-out investigation |
| G13 | No dashboard summary endpoints beyond exception insights; payment/transaction/notification totals require paginated APIs | Controllers | Dashboard uses `insights`, small latest-transaction/notification queries and counts from `totalElements`; no fabricated percentages |
| G14 | No filter on exceptions for `assignedTo`, text search or transaction reference; notifications no exception/transaction filter | `ExceptionController`, `NotificationController` | Provide only supported filters; link exception <-> notification cannot be resolved by API yet; show exceptionId in notification detail |
| G15 | Health/`actuator` is not routed by the gateway (`/api/v1/**` only); docs list local ports for Swagger | `application.yml` gateway routes; docs/api table | Frontend does not probe actuator; treats network/5xx as API errors |
| G16 | No `/me`, user profile, password reset or sign-out-everywhere; logout revokes one pair; refresh/logout fail with `503` when Redis down | ADR 0030, TokenService | Show identity from login/token; local logout clears session even if API logout fails; explain 503 |
| G17 | `RebuildResult.status` enum values not documented in one place; example shows `COMPLETED` | `ProjectionRebuildController`, rebuild service audit | Type as `STARTED | COMPLETED | FAILED`; verify exact enum values when backend endpoint is exercised in M5 |
| G18 | Notification-service has no Swagger UI base URL row and README still says five services in some places | docs/api, README | Use gateway contract; no frontend dependency on direct ports |

## 8. Business workflows the UI must respect

1. **Transaction create:** client generates one `Idempotency-Key` per submit intent, keeps it if the
   request is retried after a timeout/network error for the same customer and body, and only creates
   a new key after success or when the form is reset. `201` means created, `200` means replay.
   Cancel is allowed from `CREATED`/`PROCESSING`; refund only from `SUCCESS`; both `409` on invalid
   state.
2. **Payment:** normally created by `TransactionCreated` asynchronously. There is no payment id on
   the transaction response; manual `/payments/process` exists but the UI must not call it as a
   lookup. A retry of `FAILED` stays within the backend budget; retry of `PENDING` is recovery.
   Open circuit `503` means nothing was charged; payment stays `PENDING`.
3. **Settlement:** upload is all-or-nothing, idempotent by source + date + content hash. Batch status
   starts `RECEIVED`; run matching once; repeated runs return the stored summary. Batch results use
   `items/page` and can filter by `matchStatus`.
4. **Exceptions:** `OPEN` can be assigned/unassigned, resolved or ignored (both need notes).
   `RESOLVED`/`IGNORED` can only be reopened with a reason. All actions are one-shot and `409` on
   conflict. Reopen clears visible resolution fields; the audit is in the database, not exposed by
   another API yet.
5. **AI:** investigations are advisory; Java facts are authoritative. Always show `degraded` and
   `cached`, show `sources`, never present model text as verified fact. Questions with totals are
   deterministic; `days` is clamped by the backend to 1..90.
6. **Admin:** every requeue, DLT replay and rebuild is audited; UI asks for confirmation and shows
   the returned counts. It never retries a replay automatically.

## 9. Data and precision notes

- Timestamps are ISO-8601 instants (UTC `Z`) and `businessDate` is an ISO local date
  (`YYYY-MM-DD`). Show instants in the user's local timezone with a clear tooltip/UTC option.
- Money is decimal (`BigDecimal`). Format with `Intl.NumberFormat` using the currency code; keep
  raw values for copy; never sum/average client-side for a financial claim. Where totals are
  needed, use the backend's returned aggregates only.
- IDs are UUIDs. Customer ids are UUIDs (pseudonymous, but still avoid putting them in logs or
  analytics; URL query filters are acceptable for operator navigation).
- Upload limits observed in config: settlements 5 MB default (`SETTLEMENT_MAX_FILE_SIZE`), AI
  knowledge 2 MB default (`AI_MAX_FILE_SIZE`). Page size max 100. DLT `maxRecords` 1..1000. Outbox
  requeue list 1..100 ids.

## 10. Requirements derived from the backend

- API client must keep access token in memory and refresh safely with a single in-flight refresh.
- Forms must mirror backend validation limits, and still display `fieldErrors` from server `400`.
- Role guards must reflect actual security rules: admin-only routes are `/api/v1/admin/**` and
  `/api/v1/ai/knowledge/upload`; operator+admin routes cover everything else; `SERVICE` is never
  used by the UI.
- Error handling must cover the shared error body and `429 Retry-After`, `503` and network loss.
- Long-running AI calls need an explicit loading state and degraded result view.
- No screen may present data that the backend did not return.
