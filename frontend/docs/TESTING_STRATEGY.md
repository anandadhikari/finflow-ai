# Testing Strategy

Date: 2026-12-17. Status: 164 unit/component/integration tests, 34 mocked Playwright tests, axe
scans, responsive checks and a live 17-step browser run against the Compose stack pass; measured
results are recorded in [PROJECT_ROADMAP.md](PROJECT_ROADMAP.md). Manual a11y checks, zoom/reflow,
Firefox/WebKit and a committed `@live` Playwright suite are still open. Do not report new coverage or
pass counts until they are measured.

## 1. Goals

- Prove the UI sends and expects the real backend contract from [API_INTEGRATION.md](API_INTEGRATION.md).
- Catch role, session, validation, loading/error and state-conflict defects before a demo.
- Keep tests fast and deterministic at unit/component level; use a smaller set of real-browser E2E
  tests for critical journeys.
- Cover failure behavior, not only happy paths: `400` field errors, `401` refresh/expiry, `403`,
  `404`, `409`, `429 Retry-After`, `503` (payment circuit, revocation store, database), network
  failure, empty states, degraded AI, timeout, duplicate submit.

## 2. Test levels and tools

| Level | Tool | Scope | When |
|---|---|---|---|
| Static checks | TypeScript strict (`tsc --noEmit`), ESLint (TS, hooks, jsx-a11y), Prettier check | All code | Every PR/CI and local pre-push |
| Unit | Vitest | Pure functions: schemas, formatters, error normalizer, token/refresh queue logic, query-key factories, URL search param parsing/validation, role helpers, retry-after parser, idempotency key store | Every PR |
| Component | Vitest + jsdom + React Testing Library + user-event | Shared components (DataTable, PaginationBar, dialog/form fields, StatusBadge, Money, DateTime, JsonViewer, FileUpload, ChartContainer) and feature components with MSW/mocks | Every PR |
| Feature integration | Vitest + RTL + MSW | Full page/flow with `MemoryRouter`, QueryClient test wrapper and MSW handlers matching backend shapes: login/logout/refresh, list filters/pagination, create transaction (201/200/network), exception actions 409, settlement upload/run, AI degraded/timeout, admin confirmations | Every PR |
| Contract fixtures | MSW handlers + schema tests | Request/response fixtures for every endpoint shape; Zod schemas parse valid fixtures; typed fixtures fail on stale fields when TypeScript evolves | Every PR |
| E2E (mocked or local backend) | Playwright | Critical user journeys in real Chromium; default PR run can use a deterministic mock API mode if a full backend is not available in CI; live smoke runs against local Compose/backend separately and is tagged/nightly/manual | PR for smoke subset; live smoke manual/nightly |
| Accessibility | axe-core (vitest-axe or `@axe-core/playwright`), manual checklist | Automated serious/critical violations on pages/states; keyboard/focus/screen-reader smoke manual | PR automated; M7 full audit |
| Responsive/visual | Playwright viewport projects or manual checks | Mobile 375px, tablet 768px, desktop 1280px; check overflow, drawer, tables, dialogs; optional screenshot diff only if stable | M7/M8 |
| Performance smoke | Vite build output, bundle inspection, Lighthouse optional | No invented budgets; record actual measured bundle sizes/lighthouse when run; optimize obvious issues | M8 |

No live backend is required for unit/component/integration tests: MSW handles HTTP. E2E live smoke
uses local demo accounts from env and never production data.

## 3. Test layout and conventions

- Unit/component tests colocated as `src/.../Thing.test.tsx` (or `Thing.test.ts`). Use `describe`
  by behavior, not implementation. Query by role/label/text; avoid test ids unless no accessible
  alternative. Use `userEvent.setup()` rather than `fireEvent` where possible.
- Shared render helper `src/test/render.tsx` wraps `QueryClientProvider` (fresh client, retry false),
  `MemoryRouter`/route context, and theme provider. Provide helper `renderWithRoute`.
- MSW server started in setup with `onUnhandledRequest: 'error'` (fail on unknown requests so
  contract drift is caught). Handlers per feature under `src/test/mocks/handlers/`; override per
  test with `server.use(...)` for error cases (400/401/403/404/409/429/503/timeout/network).
- Fixtures under `src/test/mocks/data/`: typed objects matching `API_INTEGRATION.md`, anonymized
  UUIDs, no real customer names, no real tokens/passwords. Use deterministic dates/amounts. Fake
  JWT builder creates unsigned payload strings only for UI display/expiry tests; never use real keys.
- Playwright config: `baseURL` from env (`http://localhost:5173`), trace on failure, screenshot
  only on failure; projects chromium desktop + mobile viewport for key flows; avoid flaky fixed
  sleeps—use web-first assertions (`expect(locator).toBeVisible()`).
- Keep tests independent; reset QueryClient/MSW/localStorage/sessionStorage between tests.
- All test data must respect backend constraints (e.g., `amount <= 17 int digits + 2 decimals`,
  `size <= 100`, allowed enum values).

## 4. Detailed test matrix by feature

### 4.1 Auth and session

- Login form validates empty/too-long fields; submits correct body; maps `401` generic error; maps
  `400 fieldErrors`; success stores session (memory + sessionStorage refresh), navigates to `from`
  or dashboard; redirects signed-in user away from `/login`.
- Bootstrap with existing refresh token: refresh success restores session; `401` clears and sends
  to login with expired notice; `503`/network shows retry notice without refresh loop.
- API `401` triggers single-flight refresh: two concurrent requests cause exactly one
  `/auth/refresh` call and both replay once with the new access token; refresh `401` clears session
  and navigates login; auth endpoints do not trigger refresh; second `401` after replay clears
  session (no infinite loop).
- Logout sends bearer + refresh body; clears store, query cache, sessionStorage; API `503`/network
  still clears local state and shows warning.
- Role guard: operator blocked from `/admin/operations` and admin upload; admin allowed; signed-out
  redirect preserves safe `from` only (reject external `//evil` / absolute URLs).
- Token display helpers: no token in DOM/logs; roles/username shown from response.

### 4.2 Transactions

- Create schema tests: UUID, amount >0 scale 2, 17 int digits, letters; currency pattern; method
  pattern; server field error mapping.
- Create flow: `crypto.randomUUID` key in header (not body); `201` navigates detail; `200` shows
  replay info and navigates; double-click disabled while pending; network failure keeps form and
  same key on retry; after success new form gets a new key.
- List: filters rendered from URL; changing filter resets page to 0; request query string params
  correct (status, customerId, createdFrom/createdTo ISO, page, size); pagination next/prev and size
  change; empty vs filtered-empty states; loading skeleton; error retry; row link to detail.
- Detail: renders all fields/null `refundedAt`; events timeline oldest first; `publishedAt: null`
  shows "Waiting for Kafka"; cancel/refund buttons enabled only for correct statuses; confirm
  dialogs call endpoints; `409` shows conflict and refetches; polling runs for CREATED/PROCESSING
  and stops on terminal/after unmount (fake timers or MSW call count).
- Event JSON rendered as escaped text; huge payload collapses; no `dangerouslySetInnerHTML`.

### 4.3 Payments

- Lookup form validates UUID, navigates `/payments/:id`; 404 shows not-found; recent ids store/clear.
- Detail: renders payment + attempts; nulls as "—"; retry visible only for FAILED/PENDING; retry
  confirm calls endpoint; `503` shows "nothing charged, stays PENDING" guidance; `409` shows conflict
  and refetches; `SUCCEEDED`/`REFUNDED` no retry action.
- Attempt payloads collapsible/escaped.

### 4.4 Settlements and reconciliation

- Upload schema: file required, `.csv`/size limit, source pattern, business date valid; server `400`
  line-number message shown; `201` new shows batch summary/actions; `200` shows duplicate info and
  existing batch; recent batch saved in localStorage; lookup form UUID; run button calls run and
  shows summary; `409`/`400` handled.
- Batch results: header/counts/findings chart data; `RECEIVED` shows Run action; `COMPLETED` hides
  it; `matchStatus` filter + pagination request; link to exceptions with `batchId`; empty states.
- Exceptions list: filters/URL sync/pagination/empty/error; row click; insights strip.
- Exception detail: facts card shows all fields including nulls; OPEN shows assign/resolve/ignore;
  closed shows reopen; dialogs validate notes/reason/assignedTo length; blank notes blocked;
  unassign sends blank/null; success updates detail and invalidates list/insights; `409` shows
  conflict and refetch; buttons busy/disabled; `404` state.
- Insights: days selector (7/30/90) changes query and URL; cards/charts/table fallback for empty
  maps and null `oldestOpenAt`; error/loading states.

### 4.5 AI assistant

- Investigation form validates exceptionId/question (required <=1000); busy state; slow hint after
  5 s (fake timers); success shows answer, possible causes/actions, sources, modelName, createdAt,
  degraded/cached badges; degraded true shows prominent banner; cached true shows badge; empty
  sources message; `404`/`400`/`500`/timeout (30 s) behavior; no auto retry after timeout; answer
  text with `<script>`/HTML renders as text (XSS test).
- Question form: presets call endpoint with day window; custom question <=500; result shows
  `answer`, `generatedBy`, insights; loading/error.
- Knowledge search: query/topK/documentType validation; results list; empty state; error.
- Knowledge upload (admin): file type `.md/.markdown/.txt/.pdf`, size <=2 MB, documentType pattern,
  name length, roles at least one; default roles both; `201` summary; `409` duplicate name message;
  `400` PDF/no text message; non-admin sees no upload form and route/API 403 handling if attempted.

### 4.6 Notifications

- List status filter (PENDING/SENT/FAILED/all), pagination, newest-first display, null fields;
  detail all fields and plain-text body/lastError; exception link to exception detail; read-only
  (no send/edit buttons); 404/error states.

### 4.7 Admin operations

- Operator cannot see nav or page; guard blocks; admin sees tabs/cards.
- Requeue: validation 1..100 UUIDs; owner endpoint mapping correct; confirm required; result counts
  rendered; API error/correlation id; no auto retry.
- Replay: consumer mapping to all four real endpoints (table-driven test); maxRecords optional
  1..1000; default blank not sent or sent as omitted; result fields; failure count shown.
- Rebuild: confirm warning; result status/eventsApplied/failedEvents; `failedEvents > 0` error alert;
  no auto retry.
- Success/failure toasts + inline result panel; buttons busy.

### 4.8 Shared components and UX

- DataTable loading/empty/error/rows/keyboard link, horizontal scroll region accessible; pagination
  boundary disabled, size change; StatusBadge text+icon; Money formatting (null, currencies,
  tabular class) without arithmetic; DateTime local/timezone tooltip; JsonViewer escaping/copy;
  ConfirmDialog focus trap/Esc/busy; FileUpload keyboard/size/type errors; Alert roles; toast doesn't
  replace inline errors; theme toggle persists and applies class; skip link; document title updates.

## 5. Coverage expectations

Targets are goals to enforce in CI once tests exist; these are not claims of achieved coverage:
- Overall statements/lines: at least 70% for `src/` (excluding generated shadcn primitives if they
  are copied verbatim; still run interaction tests for used components).
- 85%+ on `src/lib/**` (auth token/refresh/error/format/URL helpers) and feature Zod schemas.
- Every API endpoint used by the UI has at least one MSW handler test covering success and key error
  paths; every page has loading/empty/error/success tests where meaningful.
- No merge with failing lint/typecheck/unit tests; coverage threshold configured in
  `vitest.config.ts` at M3 and adjusted only with documented reason (never lowered to hide gaps).

## 6. End-to-end and live smoke flows (Playwright)

Priority journeys (desktop first; key forms on mobile viewport):
1. Sign in as operator, see dashboard, refresh session, sign out; expired session redirects to login.
2. Role separation: operator cannot open admin operations or knowledge upload; admin can.
3. Transaction: create (new key), view list/filter, detail, event history, cancel/refund state
   buttons, replay idempotency via network retry or repeated submit.
4. Payment: open known payment id, view attempts, retry error/success path (mock or seeded data).
5. Settlement: upload CSV, run reconciliation, view batch results, filter exceptions, open
   exception detail, resolve/ignore/reopen (state transitions mocked or live).
6. AI: open exception, start investigation, see loading and either model or degraded answer with
   sources; ask aggregate question; knowledge search; admin upload.
7. Notifications: filter/detail.
8. Admin: requeue/replay/rebuild forms with validation and confirm; verify result panel (mock or
   live local cluster).
9. Rate limit `429` shows Retry-After countdown and blocks duplicate submit until ready.
10. Backend unavailable/503 shows error states with retry and correlation id (where present).

Live smoke suite:
- Tagged `@live` (not run by default PR job if backend unavailable), uses `E2E_BASE_URL`,
  `E2E_OPERATOR_USERNAME/PASSWORD`, `E2E_ADMIN_USERNAME/PASSWORD` env vars; never logs tokens or
  passwords. Creates only test data prefixed/tagged if backend supports; otherwise uses existing
  read-only pages and local demo stack. Record actual run results in roadmap/docs only after run.

## 7. Accessibility and responsive checks (M7)

- Automated: axe scan on every route in default/loaded/empty/error/dialog-open states; fail on
  serious/critical violations. Use `@axe-core/playwright` in E2E for main pages and vitest-axe for
  key components.
- Keyboard: tab through login, sidebar, create form, dialogs, table pagination, upload, admin
  forms; focus visible; Esc closes dialogs; focus returns; no keyboard traps.
- Screen reader smoke: headings/landmarks, labels, error announcements, toast live regions, dialog
  descriptions, table headers; document actual observations.
- Zoom/reflow: 200% zoom and 400% reflow at 1280px; test mobile 375px with drawer, forms, tables,
  dialogs, charts.
- Contrast: check token pairs with a contrast tool at implementation; record measured results; no
  claims before checking.
- Motion: `prefers-reduced-motion` disables non-essential transitions.

## 8. CI test gates (planned)

For `frontend/` workflow:
1. `npm ci`
2. `npm run typecheck` (`tsc --noEmit`)
3. `npm run lint`
4. `npm run test -- --run --coverage` (Vitest; coverage thresholds)
5. `npm run build`
6. Playwright smoke (mock/API-dependent; decide runner capability) and optional axe check.
Live backend smoke stays manual/nightly until a CI backend service is available. No test claims
are made for backend behavior; backend tests remain in Maven.

## 9. Defect handling

- A failing test for a real backend contract mismatch is a defect; fix frontend types/handlers or
  record backend gap. Do not weaken assertions to pass.
- Flaky tests are fixed or quarantined with an issue note; no arbitrary retries/timeouts to hide
  flakiness.
- Test fixtures and docs updated together when backend contracts change.
