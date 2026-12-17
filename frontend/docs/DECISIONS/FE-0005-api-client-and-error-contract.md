# FE-0005 — API client and shared error contract

- **Date:** 2026-12-17
- **Status:** Accepted
- **Scope:** HTTP transport, error normalization, contract types
- **Related:** [../API_INTEGRATION.md](../API_INTEGRATION.md), [../BACKEND_ANALYSIS.md](../BACKEND_ANALYSIS.md)

## Context

The backend returns one JSON error shape for all failures (`timestamp`, `status`, `error`,
`message`, `path`, `fieldErrors`), including filter-chain `401`/`403` written by
`SecurityErrorWriter`. The gateway sets/forwards `X-Correlation-Id`, returns `429` with
`Retry-After`, and enforces CORS with a fixed header list. List endpoints use a custom
`PageResponse` with `items/page/size/totalElements/totalPages` (docs saying Spring's
`content/number` are stale). The UI must show validation field errors, distinguish auth/conflict/
rate-limit/service errors and never retry financial writes silently.

## Decision

1. Use **Axios 1.x behind one wrapper** (`src/lib/api/client.ts`) configured from validated
   `VITE_API_BASE_URL`. Components never import Axios; feature API functions use the wrapper.
2. Request interceptor: attach `Authorization: Bearer` from the auth store; generate/send
   `X-Correlation-Id` (UUID) when desired and capture response `X-Correlation-Id`.
3. Response/error interceptor: normalize every failure to `ApiError` with `status`, `code`
   (`network`/`timeout`/`http`), `message` (server message when present), `fieldErrors`,
   `correlationId`, `retryAfterSeconds`. Handle `401` refresh/replay once (FE-0004).
4. Timeouts: 15 s normal calls, 30 s AI investigation, 60 s uploads; use AbortController where UI
   needs cancellation.
5. Mutations and queries: no automatic retry for writes; safe GET retries configured in TanStack
   Query only; `429` shows a `Retry-After` countdown and blocks duplicate submit (no auto retry);
   `409` triggers refetch + conflict message; `503` uses service-specific guidance (payment
   circuit: nothing charged; refresh/logout: revocation store unavailable).
6. Types mirror actual DTOs; shared `PageResponse<T>` uses `items/page/size/totalElements/
   totalPages`; `fieldErrors` map to form fields via helper. Update types/handlers/tests/docs
   together when backend changes.
7. Contract gaps tracked in BACKEND_ANALYSIS (G1–G18): use lookup/recent-id workarounds where no
   list endpoint exists; do not call write endpoints (`/payments/process`, webhooks) to simulate
   reads; verify decimal string amount acceptance at M3/M5 and request backend fix if needed.

## Alternatives considered

- **Native fetch:** removes a dependency, but requires reimplementing timeout/error normalization/
  refresh queue; more bespoke code to test.
- **Axios interceptors with automatic retry library:** rejected; hidden retries on financial writes
  are unsafe. Only token refresh replay is automatic.
- **OpenAPI codegen client:** generation adds tooling/complexity and would still need wrappers;
  handwritten typed API functions for this endpoint count are simpler; revisit if API grows large.

## Consequences

- Positive: one consistent error UX, correlation id support, field error mapping, safe refresh
  handling, typed contracts from actual code.
- Negative: interceptor complexity must be tested; one dependency added; backend doc drift must be
  handled in our types and reported. Money JSON number precision limitation remains until backend
  change (G6).
