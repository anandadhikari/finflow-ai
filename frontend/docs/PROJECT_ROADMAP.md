# Frontend Project Roadmap

Date: 2026-12-17. This document defines milestones M0–M8 and the task-level execution roadmap. It is
the single planning source for frontend work. Update task status only when its Definition of Done
is met and checked. M0–M2 are documentation/design phases and were marked Completed for their
documented deliverables. M3–M8 code and configuration now exist under `frontend/` (and deployment
files in the repository root); measured results and open items are recorded in each milestone
section below. Frontend code is committed and pushed through `849e8b8`; two E2E fixes from
2026-12-18 (IST) are local changes not yet committed.

## Status summary

| Milestone | Title | Status | Complexity | Depends on |
|---|---|---|---|---|
| M0 | Backend analysis and requirements | Completed (documents) | S | Backend code/docs |
| M1 | Technology selection and architecture | Completed (design + ADRs) | M | M0 |
| M2 | UI/UX and design system | Completed (specification) | M | M0, M1 |
| M3 | Frontend foundation | Completed (committed `739e8b3`; 2026-12-17) | M | M1, M2 |
| M4 | Authentication and core infrastructure | Completed (live login, refresh and CORS verified 2026-12-17 UTC) | M | M3 |
| M5 | Core feature implementation | Completed (live contract check ran 2026-12-17 UTC) | L | M4 |
| M6 | Advanced features and visualizations | In Progress (charts/dashboard/AI/admin polish done; table refinements partial) | M | M5 |
| M7 | Testing and quality assurance | In Progress (164 unit/component tests, 34 mocked Playwright checks and 17 live browser steps pass; manual a11y checks, zoom/reflow, Firefox/WebKit and a committed `@live` suite not done) | M | M3–M6 (incremental) |
| M8 | Optimization and production readiness | In Progress (image, container and full-stack Compose live smoke pass; K8s cluster smoke and CI run not run; E2E fixes are local changes) | M | M5–M7 |

Complexity: S = small, M = medium, L = large. These are planning estimates, not measured
durations. No calendar dates or velocity are invented.

---

## M0 — Backend Analysis and Requirements

**Status:** Completed (2026-12-17) for the analysis document. Any live contract verification
against the running backend remains a task in M5.

**Objective:** Understand every backend capability, contract, role rule, workflow and limitation
before any frontend code is written, and map capabilities to screens and components.

**Tasks and subtasks:**
- Read README, AGENTS rules, architecture docs, API reference, ADRs 0001–0030, controllers, DTOs,
  security configs, enums, application config limits.
- Inventory endpoints with methods, paths, roles, request/response shapes, validation limits,
  statuses, headers, pagination.
- Map workflows (transaction saga states, payment retry, settlement upload/run, exception
  lifecycle, AI investigation/question/knowledge, notifications, admin operations).
- Identify gaps/inconsistencies between docs and code (G1–G18) and decide frontend workarounds.
- Define derived requirements for API client, auth, roles, errors, states, precision, uploads.

**Dependencies:** Backend repository and documentation as of 2026-12-17.

**Deliverables:** [BACKEND_ANALYSIS.md](BACKEND_ANALYSIS.md); requirements reflected in
[API_INTEGRATION.md](API_INTEGRATION.md), [ROUTING_AND_NAVIGATION.md](ROUTING_AND_NAVIGATION.md),
[UI_UX_DESIGN.md](UI_UX_DESIGN.md).

**Acceptance criteria:**
- Every backend endpoint intended for the UI is listed with actual role and contract, derived from
  source not guessed.
- All frontend-facing capabilities map to a page/component.
- Gaps/inconsistencies have a documented workaround or backend request; no fake data workaround.
- Docs/code contradictions (pagination envelope, investigation facts, assignment blank, cancel
  states, PDF upload, money precision) are recorded.

**Testing requirements:** Source review; re-check contracts against live gateway in M5 when API
is available (task FE-M5-13). No runtime tests in M0.

**Potential risks:** Backend docs drift; DTO fields change; unpaginated/missing endpoints limit UX.

**Definition of Done:** Analysis and gap list reviewed; API integration contracts typed; no open
questions blocking M1. (Done for planning; live check is tracked in M5.)

---

## M1 — Technology Selection and Architecture

**Status:** Completed (2026-12-17) as design and ADRs.

**Objective:** Choose the frontend stack and define architecture, layers, state split and folder
structure with trade-offs recorded.

**Tasks and subtasks:**
- Evaluate React/Vue/Angular, Vite, TypeScript, UI kits/Radix/Tailwind, query/cache libs, forms,
  charts/tables, testing and deployment tooling (need, suitability, alternatives, disadvantages).
- Decide SPA vs SSR/BFF; define responsibility layers and data/error/auth flows.
- Define feature-oriented folder structure and public module boundaries.
- Record ADRs FE-0001 to FE-0008.

**Dependencies:** M0.

**Deliverables:** [TECH_STACK.md](TECH_STACK.md), [FRONTEND_ARCHITECTURE.md](FRONTEND_ARCHITECTURE.md),
[FOLDER_STRUCTURE.md](FOLDER_STRUCTURE.md), [STATE_MANAGEMENT.md](STATE_MANAGEMENT.md),
[DECISIONS/](DECISIONS/README.md) FE-0001–FE-0008.

**Acceptance criteria:**
- Each major dependency has rationale, alternatives and disadvantages; one final choice per area.
- Architecture covers auth, API client, error flow, server/client state, routing, features and
  deployment.
- No unnecessary dependencies (no Redux/Next/GraphQL/Storybook mandate).
- Folder structure supports adding features without restructuring shared layers.

**Testing requirements:** Document review; version compatibility verification at M3 installation.

**Potential risks:** Library peer-dependency mismatch (React 19 vs chart lib/Zod/resolvers) —
resolve at M3 with `npm view` and tests; do not force legacy peers without ADR update.

**Definition of Done:** All architecture docs and ADRs written; M2 can design against them.

---

## M2 — UI/UX and Design System

**Status:** Completed (2026-12-17) as specification; no coded components.

**Objective:** Design the complete application experience, page hierarchy, visual system, reusable
components, states, responsiveness and accessibility targets before coding.

**Tasks and subtasks:**
- Define app shell, sidebar/header/footer, auth layout, mobile drawer.
- Design dashboard, transactions, payments, settlements/batches, exceptions, insights, AI
  assistant/knowledge, notifications, admin operations, error pages.
- Map every backend capability to a page/component (including gap workarounds).
- Define design tokens (colour light/dark, typography, spacing, radius, motion), status tone/label
  mapping, component specs, form validation table, loading/empty/error/success rules.
- Define responsive breakpoints and accessibility requirements (target WCAG 2.2 AA).

**Dependencies:** M0, M1.

**Deliverables:** [UI_UX_DESIGN.md](UI_UX_DESIGN.md), page map in
[ROUTING_AND_NAVIGATION.md](ROUTING_AND_NAVIGATION.md), form rules in
[API_INTEGRATION.md](API_INTEGRATION.md).

**Acceptance criteria:**
- Every page has purpose, data source, actions, states and responsive behavior defined.
- Every backend capability appears in the capability map; gaps handled without fake UI.
- Design tokens and component behaviors cover accessibility (labels, focus, keyboard, non-colour
  status, chart alternatives).
- AI degraded/cached and verified-facts separation are explicitly designed.

**Testing requirements:** Design review against backend capabilities; M7 will verify contrast,
keyboard and responsive behavior on implementation (no claims now).

**Potential risks:** Overly dense screens on mobile; token colour contrast needs verification at M7;
AI panel layout depends on long text — handled with scrollable plain text and stacked layout.

**Definition of Done:** UI/UX document and route/page map complete enough to build M3 shell and
M5 pages without new design questions.

---

## M3 — Frontend Foundation

**Status:** Completed (2026-12-17); committed as part of `739e8b3`.

**Objective:** Initialize the frontend project and shared infrastructure so features can be built
consistently.

**Tasks and subtasks:**
- Create `frontend/` Vite React TS project files (`package.json`, tsconfig strict variants,
  Vite config, Tailwind 4, ESLint flat config, Prettier, `.env.example`, `.gitignore`,
  `.editorconfig`, `index.html`, `public/`).
- Install and pin dependencies (verify exact versions via `npm view`); commit lockfile.
- Add `src/main.tsx`, `src/app/` providers (QueryClient defaults, router skeleton, toast, theme),
  layouts (`AuthLayout`, `AppLayout` shell), error boundary, skip link, 404/403 pages.
- Implement design tokens (`styles/tokens.css`, `globals.css`) light/dark; theme toggle/persistence.
- Build shared UI primitives (button, input, textarea, select, label/form field, card, badge,
  dialog/confirm, sheet, dropdown, tabs, tooltip, table, skeleton, alert, separator, checkbox,
  switch) per `UI_UX_DESIGN.md`.
- Build common components (PageHeader, DataTable, PaginationBar, Loading/Empty/Error states,
  StatusBadge, Money, DateTime, JsonViewer, CopyButton, FileUpload, ChartContainer, FilterBar,
  SectionCard, ConfirmDialog).
- Configure Vitest/jsdom/setup/render helper/MSW base; Playwright config; npm scripts.
- Verify Vite dev server starts on 127.0.0.1:5173 and build succeeds; record measured results.

**Dependencies:** M1, M2.

**Deliverables:** Initialized project with shell, design system primitives, shared components,
routing skeleton, test/build tooling; README quick-start updated if needed.

**Acceptance criteria:**
- `npm ci`, `npm run typecheck`, `npm run lint`, `npm run test -- --run`, `npm run build` pass.
- Dev server starts on 127.0.0.1 (not 0.0.0.0) port 5173; loads shell/login placeholder.
- Theme toggle works light/dark/system; tokens applied; no raw hex in components (lint/review).
- App shell is keyboard navigable with skip link, sidebar drawer on mobile; 404/403 rendered.
- Shared component tests cover primary behaviors/states; MSW setup catches unhandled requests.

**Testing requirements:** Unit/component tests for shared components built in M3; typecheck/lint/
build; manual first look at shell at desktop and mobile widths (do not claim accessibility fully
verified until M7).

**Potential risks:** Peer dependency mismatch; overbuilding shadcn components; Tailwind 4 config
learning curve; test setup friction with jsdom. Mitigate by minimal component set actually used.

**Definition of Done:** Foundation merged locally with passing checks, shell and primitives
reviewable, M4 can implement auth without adding tooling.

**Verified results (measured 2026-12-17):**
- `npm ci`: passed, 0 vulnerabilities. `npm warn install-scripts` listed `esbuild` and `msw`
  install scripts as not covered by npm allowScripts; the build and tests ran normally.
- `npm run typecheck`: passed (`tsc -b`). `npm run lint`: passed (0 errors, 0 warnings).
- `npm test -- --run`: 15 test files, 74 tests passed.
- `npm run test:coverage`: passed the configured thresholds (lines 70, statements 70, functions 70,
  branches 60); measured totals: lines 91.15%, statements 90.64%, functions 92%, branches 86.49%.
  This is the M3 foundation scope only, not the full future app.
- `npm run build`: passed with Vite 7.3.8 in 4.30 s; `index-*.js` 478.04 kB (gzip 151.37 kB) and
  `index-*.css` 36.11 kB (gzip 9.53 kB).
- Dev server: Vite v7.3.8 ready in 517 ms on `http://127.0.0.1:5173/` (loopback only); `GET /` and
  `GET /src/main.tsx` returned HTTP 200. Browser preview checked at 1280x800 (sidebar shell) and
  375x812 (mobile navigation sheet opens and closes). Theme cycling/persistence, skip link,
  breadcrumbs, 404/403 and the login placeholder were checked through component/shell tests.
- Not yet verified: Playwright E2E (config and smoke spec exist; browsers not installed and the
  spec was not run), full axe/keyboard/screen-reader accessibility (M7), visual contrast (M7).

**Complexity:** M.

---

## M4 — Authentication and Core Infrastructure

**Status:** Completed (2026-12-17; live login, refresh, logout and CORS verified 2026-12-17 UTC against the Compose stack).

**Objective:** Wire the real API gateway auth, API client, role guards, error handling and state
management.

**Tasks and subtasks:**
- Implement `lib/config/env.ts` (validate `VITE_API_BASE_URL`), endpoints constants.
- Implement Axios client: base URL, `Authorization` injection, `X-Correlation-Id` capture/generation,
  timeouts, error normalizer (`ApiError`), multipart handling.
- Implement refresh token storage in `sessionStorage`, access token in memory store, JWT display
  decoder, role helpers; single-flight refresh queue with one replay; exclude auth endpoints;
  bootstrap refresh on app start; logout flow clears cache/local state even on failure.
- Implement login page/form (RHF+Zod), `RequireAuth`, `RequireRole`, redirects with safe `from`,
  session-expired notice, user menu with roles/logout.
- Implement route tree with lazy pages placeholders and guards; navigation metadata from
  `lib/constants/navigation.ts`.
- Add `QueryClient` defaults and query key utilities; error toast/inline accord; 429 Retry-After
  cooldown hook; 401/403/404/409/503 handling patterns.
- Tests: login, bootstrap, refresh single-flight, logout failure, guards, error mapping, token
  storage security.

**Dependencies:** M3; backend auth API and gateway CORS (already implemented).

**Deliverables:** Working login/session/guards against mock API (and live gap check when backend
available), shared API/error infrastructure.

**Acceptance criteria:**
- Login/logout/refresh work with MSW contract; no token in localStorage/URL/logs; refresh only
  once per 401 burst; failed refresh redirects to login; logout clears state on 503.
- Operator vs admin routes guarded; backend 403 shown as permission error without retry loops.
- `429` shows Retry-After and blocks repeat submit; errors use shared shape and fieldErrors.
- All M4 tests/typecheck/lint pass.

**Testing requirements:** Unit tests for token/refresh/error/roles; integration tests for login,
bootstrap, guards, interceptor with concurrent requests; component tests for login form/user menu.

**Potential risks:** Refresh race conditions/multiple tabs; `503` bootstrap loop; redirect loops
with `from`; sessionStorage token exposure documented in SECURITY. Keep refresh single-flight and
test it.

**Definition of Done:** Auth and API foundation verified with tests; feature pages can call API
through hooks with consistent errors/loading.

**Verified results (measured 2026-12-17):**
- `npm run typecheck`, `npm run lint`, `npm run format:check`: passed.
- Unit/component/integration tests with MSW (whole suite, including M5/M6 tests): 27 files, 164 tests
  passed at the latest run (163 at the time of the M4/M5 pass). M4 tests: `src/features/auth/auth.test.tsx` (17 tests), `src/lib/api/errors.test.ts`,
  `src/lib/auth/auth-helpers.test.ts`, `src/lib/utils/validation.test.ts`, `src/features/schemas.test.ts`.
- Covered by tests: login validation and error mapping, bootstrap refresh, single-flight refresh with
  one replay, failed refresh clears session, logout clears state on 503, operator/admin route guards,
  `400/401/403/404/409/429/503` error mapping.
- Live backend check (2026-12-17 UTC, full Compose stack): operator and admin login worked through
the deployed frontend origin; a full page reload restored the session with the refresh token;
sign-out returned to login; the operator got the forbidden page for `/admin/operations`. CORS
preflight from `http://localhost:5173` returned 200 with the expected headers.

**Complexity:** M.

---

## M5 — Core Feature Implementation

**Status:** Completed (2026-12-17) for all pages, mock-contract tests and the live contract check (FE-M5-13, run 2026-12-17 UTC against the full Compose stack).

**Objective:** Implement all identified pages and workflows with real API integration, validation
and feedback.

**Tasks and subtasks:**
- Transactions: create page (idempotency key, validation, 201/200/network handling), list with URL
  filters/pagination/table, detail with facts/events polling, cancel/refund dialogs, status/refund
  indicators.
- Payments: lookup page (UUID form, recent ids browser-only), detail with attempts and retry action
  with status-specific copy/503/409 handling.
- Reconciliation: settlement upload (multipart, CSV help, 201/200, recent batches browser-only,
  batch lookup), batch results page (summary, findings chart/table, matchStatus filter/pagination,
  run action for RECEIVED, link to exceptions), exceptions queue (filters/URL/pagination/insights
  strip), exception detail (facts, assign/unassign, resolve, ignore, reopen, 409 refetch).
- Notifications: list with status filter/pagination, detail read-only, links/copy.
- AI: InvestigationPanel in exception detail (facts separation, degraded/cached, timeout, plain
  text); AI Assistant page (question presets/free text/days, deterministic answer + insights);
  knowledge search; admin knowledge upload (PDF/text, roles, 2MB, 409).
- Admin: operations page (requeue owner mapping, DLT replay all four consumer mappings with
  correct endpoints, projection rebuild) with confirm dialogs and result panels.
- Dashboard page with real insights/recent lists/quick actions and AI question strip.
- Error/empty/loading/success state coverage per page; document titles/breadcrumbs; responsive
  tables/forms/dialogs; accessibility labels/keyboards.
- Contract check against a live local backend (or minikube gateway port-forward) and record
  observed results; resolve G6 amount string verification and G17 rebuild status spelling.

**Dependencies:** M4; backend stack for live smoke (Compose or minikube); M2 specs.

**Deliverables:** All M5 pages and feature modules per [UI_UX_DESIGN.md](UI_UX_DESIGN.md); MSW
handlers/fixtures for each endpoint; live contract checklist results.

**Acceptance criteria:**
- Every mapped backend capability has a working UI path; missing-list gaps are handled honestly
  (lookup/recent-browser-only notes; no fake data).
- Forms mirror backend validation; server fieldErrors map to fields; 400/401/403/404/409/429/503
  and network errors show clear states; financial writes never auto-retry.
- Role visibility correct (operator vs admin); AI degraded/cached displayed; facts separated from
  model hypotheses; plain-text rendering.
- All feature tests, typecheck, lint and build pass; key live contract checks observed and recorded
  (no unverified claims).

**Testing requirements:** Unit tests per schema/helper; component/integration tests per page flow
and failure paths (see TESTING_STRATEGY matrix); live contract checklist against local backend or
mock if backend unavailable (state which was run).

**Potential risks:** Backend gaps G2/G3/G4/G13 limit UX; AI calls are slow (13.88 s median measured)
and degrade under concurrency — UI must handle loading/timeout; money precision; backend contract
drift discovered only on live check. Mitigate with contract checklist and no fake fallbacks.

**Definition of Done:** M5 pages complete and tested per milestone checklist; all existing tests
pass; live checks done where possible and gaps/remaining work noted; docs/roadmap updated.

**Verified results (measured 2026-12-17):**
- Pages implemented: transactions (list/create/detail with events, cancel, refund), payments (lookup,
  detail, retry), reconciliation (settlement upload, batch results, exceptions queue, exception detail,
  insights), AI assistant and knowledge, notifications (list/detail), admin operations, dashboard.
- MSW mock handlers in `src/test/mocks/handlers/index.ts` cover all endpoints used by the UI, including
  a raw multipart parser for test uploads (jsdom FormData is not compatible with the Node parser).
- Feature tests pass: transactions 9, payments 4, reconciliation 12, AI 9, notifications 4, admin 6,
  dashboard 3 (whole suite 163 tests at the M5 pass; 164 after the M7 review test, 27 files passed).
- FE-M5-13 live contract check (2026-12-17 UTC, Compose stack with all six services): passed via 17
  browser steps. Observed: login/refresh/logout; transaction create + settlement and event history;
  refund; payment lookup with attempts; settlement upload, run, batch results and filter; exception
  assign/resolve/reopen/ignore/reopen; notification list/detail/link; AI investigation (one
  cold-model degraded fallback at the 20 s budget, then a model answer); deterministic question;
  knowledge upload + live vector search; admin DLT replay and projection rebuild. G6: REST money
  fields returned as JSON numbers and displayed with currency (for example `INR 2,500.00`); the
  backend gap remains. G17: rebuild status returned `COMPLETED`.
- Not rechecked live in this pass: transaction idempotency replay `200`, payment retry, valid outbox
  requeue and 429 handling.

**Complexity:** L.

---

## M6 — Advanced Features and Visualizations

**Status:** In Progress (2026-12-17). Dashboard/insights/batch charts, AI answer presentation and admin result panels are implemented and tested. Table refinements FE-M6-04 and FE-M6-06 are partial.

**Objective:** Deliver polished dashboard/insights visualizations and advanced interactions on top
of the core data.

**Tasks and subtasks:**
- Dashboard KPI cards/charts with exception insights (severity donut/bar, category change grouped
  bar this vs previous window), window selector, accessible table alternatives, empty states.
- Insights page charts + detailed tables/counts + AI question presets and answer/insights view.
- Batch findings visualization on batch results (status distribution bars, counts).
- Transaction event timeline polish (payload JSON viewer search/copy, unpublished/published
  indicator, polling hint/pause).
- AI answer presentation polish (structured facts vs hypotheses, sources, degraded/cached badges,
  loading progress hint, copy answer, recent investigation in session cache? no list API).
- Admin result panels polish and confirmation UX.
- Table UX refinements: column truncation/tooltips, sticky header/first column, keyboard row links,
  filter chips, URL sync, page-size selection.
- Optional: saved local UI preferences only (no server-side saved views API exists).

**Dependencies:** M5.

**Deliverables:** Dashboard/insights/batch charts and polished advanced interactions.

**Acceptance criteria:**
- Charts use only backend-provided aggregates; no client-invented percentage/trend; labels/units
  accurate; charts have text summaries/data table alternatives and accessible names.
- Empty data does not render misleading empty axes without explanation.
- Loading/error/refresh states work; dashboard remains useful if AI question strip fails.
- Tests cover chart data transforms/empty states and accessibility summary; build/lint/test pass.

**Testing requirements:** Component tests for chart containers/data mapping/empty states/table
alternatives; integration tests for dashboard composed queries and insights window changes; axe
check on charts/pages.

**Potential risks:** Chart bundle size (lazy load), accessibility of custom SVG, visual clutter on
mobile. Keep charts few and purposeful; test responsive layout.

**Definition of Done:** M6 features implemented and reviewed; no fake metrics; checks pass.

**Verified results (measured 2026-12-17):**
- Dashboard and insights show exception charts (severity mix, category change this vs previous window)
  with text summaries/table alternatives and a window selector; batch results show findings counts;
  AI panels separate verified facts from model text with degraded/cached badges; JSON payloads render
  as escaped text with copy.
- Dashboard tests pass (3 tests: KPIs/charts/preview/quick actions, question strip failure isolation,
  per-section errors without breaking the page).
- Not done: column tooltip/sticky-column refinements, event payload search, filter chips and page-size
  selection are partial; chart axe checks were not run.

**Complexity:** M.

---

## M7 — Testing and Quality Assurance

**Status:** In Progress (2026-12-17 UTC, after the live full-stack run). 164 unit/component tests,
34 mocked Playwright checks and 17 live browser steps pass. Manual keyboard/screen-reader checks,
zoom/reflow, Firefox/WebKit and a committed `@live` Playwright suite are not done.

**Objective:** Complete automated and manual quality gates: unit/component/integration/E2E,
accessibility, responsive, cross-browser smoke and failure-path coverage.

**Tasks and subtasks:**
- Raise/maintain coverage targets per TESTING_STRATEGY; add missing tests for M5/M6 features and
  shared components.
- Complete MSW contract fixture coverage for every endpoint used; Zod fixture validation tests.
- Build Playwright E2E suite for priority journeys (auth/roles, transactions, reconciliation
  exceptions/upload, AI degraded, notifications, admin operations, 429/503 handling); separate
  mocked/PR-safe vs `@live` local backend smoke.
- Configure axe checks for routes/states; fix serious/critical issues; manual keyboard, focus,
  screen-reader smoke, zoom/reflow checks.
- Responsive checks at 375/768/1024/1280 widths; fix overflow, drawer, table, dialog, form issues.
- Cross-browser smoke (Chromium required; Firefox/WebKit optional if effort allows).
- Run full verification command set and record measured results (test counts, coverage, axe
  findings, build output) in roadmap/docs; no invented numbers.

**Dependencies:** M3–M6 (incremental test authoring starts in M3).

**Deliverables:** Complete test suites and QA report/checklist with observed results; fixes for
found defects.

**Acceptance criteria:**
- Coverage targets from TESTING_STRATEGY met (measured with Vitest); all tests pass.
- Priority E2E journeys pass against mocked API and, where environment available, `@live` smoke
  against local backend with results recorded.
- axe automated scan has no serious/critical violations on main routes/states; manual accessibility
  checklist completed with findings/fixes.
- No horizontal page scroll at tested mobile widths; keyboard and screen-reader smoke done.
- `typecheck`, `lint`, `format:check`, unit/component tests, build pass.

**Testing requirements:** This milestone is the testing closure; run the complete suite locally/CI,
record actual results, fix failures rather than skipping/weakening assertions.

**Potential risks:** E2E flakiness/time; live backend availability; accessibility issues in custom
components/charts; time spent on low-value tests. Prioritize critical journeys and failure states;
use stable selectors/roles and MSW for deterministic tests.

**Definition of Done:** QA checklist complete; measured results recorded honestly; defects fixed or
documented with owner/backend gap; no known critical UX/security bug.

**Verified results (measured 2026-12-17, quality pass):**
- `npm run typecheck`, `npm run lint`, `npm run format:check`: passed.
- `npm run test:coverage`: 27 test files, 164 tests passed; thresholds (lines/statements/functions 70,
  branches 60) passed. Measured totals: statements 89.66%, branches 80.28%, functions 90.4%, lines
  90.49%.
- Playwright (`npx playwright test`): 34 tests passed in 49.0 s across `chromium-desktop` (33) and
  `chromium-mobile` Pixel 7 (1). Breakdown: 6 shell/auth smoke tests, 21 mocked feature journeys
  (transactions/payments 6, reconciliation 6, AI/notifications 5, admin 4), 3 axe scans, 3 responsive
  tests, 1 Pixel 7 mobile journey. All use the browser-level mock API in `e2e/fixtures/mock-api.ts`
  (stateful, covering all endpoints); no live backend was used.
- Axe (`@axe-core/playwright`, tags wcag2a, wcag2aa, wcag21a, wcag21aa, wcag22aa): 30 scans (24
  operator scans including dark theme and dynamic answer states, 5 admin scans including the mobile
  drawer, 1 login scan) reported 0 violations after the fixes below.
- Responsive: 14 routes at 375, 768, 1024 and 1280 px (56 route checks) showed no horizontal page
  scroll; the mobile drawer opens, navigates and closes at 375 px; all admin tabs fit at 375 px.
- Fixed during this pass:
  1. Light-theme status colours `--success`, `--warning` and `--info` were darkened
     (`#065f46`, `#92400e`, `#075985`) to pass color-contrast as badge text over tinted backgrounds
     (found by axe on the OPEN warning badge).
  2. Long question preset buttons now wrap instead of widening the AI/dashboard cards at 375 px.
  3. StatCard and DateTime can shrink and wrap (`min-w-0`, `break-words`, `whitespace-normal`), so
     the "Oldest open" card no longer overflows the four-column KPI grid at 1280 px.
  4. The DataTable scroll container is now `relative`, so absolutely positioned `.sr-only` labels
     stay inside it and no longer add page-level horizontal scroll on exceptions and notifications;
     Card now has `min-w-0`.
  5. After a reconciliation run on the settlement upload page, the result card now updates the batch
     status, counts and completion time from the run response. Before this fix the Run button stayed
     enabled and the badge stayed Received; the new E2E journey found it.
- Review pass after the commit:
  1. Removed the unused `pages/PlaceholderPage.tsx` left from M3.
  2. `PublicOnlyRoute` now uses the shared `safeRedirect` helper instead of a second redirect rule.
  3. Removed a stale `["insights"]` query invalidation and redundant Axios flags on the refresh call.
  4. `formatMoney` now formats decimal text with BigInt grouping and preserves every digit of long
     strings such as `9007199254740993.99` (previously it converted the string to a Number first).
  5. Clicks on links, buttons or form controls inside a clickable `DataTable` row no longer also
     trigger the row action, so Copy and exception links keep their own action. Covered by a unit test.
- Live full-stack browser run (2026-12-17 UTC, Compose stack with all six services, PostgreSQL,
  Kafka, Redis, frontend and Ollama; temporary Playwright script): gateway smoke passed and 17/17
  browser steps passed with 0 console or page errors (7 aborted GET requests from route changes were
  also observed). Steps: operator login; refresh after reload; transaction create + settlement;
  refund; payment lookup + attempt; settlement upload + run; batch filter + exception; exception
  assign/resolve/reopen/ignore/reopen; AI investigation; insights window + table alternative;
  notification list/detail/link; deterministic question + operator guards; admin login; knowledge
  upload + live vector search; DLT replay; projection rebuild; admin sign-out. Two AI investigation
  runs were observed: one cold-model run returned the fact-only `Degraded fallback` at the 20 s
  budget with `README.md` as source; the next run returned a `Model answer`.
- Defects found live and fixed after the review pass:
  1. Nginx CSP `font-src 'self'` blocked an inlined data-URL JetBrains Mono font in the browser
     console. Fixed to `font-src 'self' data:`; the rerun had no CSP violations.
  2. Projection rebuild over 27,083 events took 44 s on the backend, but the frontend used the
     15 s default timeout and showed `Rebuild failed` while the backend audit said `COMPLETED`.
     Fixed with a 180 s timeout (`REBUILD_TIMEOUT_MS`) and a timeout-specific warning that the
     backend may still finish; the live rerun over 27,097 events showed `COMPLETED`, 0 failed.
- Checks after the E2E fixes: format:check, typecheck and lint passed; 164 tests passed; `npm run
  build` passed in 7.42 s; frontend and gateway Docker images were rebuilt from current source.
- Not done: manual keyboard/screen-reader audit; zoom/reflow (200%) and reduced-motion checks;
  Firefox/WebKit; a committed `@live` Playwright suite; a browser 429 cooldown journey (covered only
  by component tests).

**Complexity:** M.

---

## M8 — Optimization and Production Readiness

**Status:** In Progress (2026-12-17 UTC). Docker image, container smoke, Compose config, Kubernetes manifests, CI workflow and docs are in place. Full-stack Compose smoke and live browser run passed; Kubernetes cluster smoke and CI run were not run. E2E fixes are local changes.

**Objective:** Prepare the frontend for reliable delivery: performance checks, security headers,
Docker image, Compose/Kubernetes integration, CI and documentation.

**Tasks and subtasks:**
- Review bundle output; route/chart lazy splitting; tree-shake unused imports; remove dev logs;
  measure build output and record measured sizes (no invented budgets).
- Final security review against SECURITY.md checklist: CSP/headers, no token leaks, no
  dangerouslySetInnerHTML, dependency audit, CORS origin config, file upload validation, source
  maps policy (disable or restricted; do not expose secrets).
- Create Dockerfile (multi-stage Node 22 -> nginx-unprivileged), nginx.conf (SPA fallback,
  /healthz, cache, gzip, security headers), .dockerignore; build and run container; verify.
- Integrate Compose (`frontend` service, port 5173, env build arg) and verify against local stack.
- Add Kubernetes manifests (Deployment/Service/Ingress/Probes/resources) and gateway
  CORS_ALLOWED_ORIGINS update plan; verify on local minikube if available; record observed results.
- Add `.github/workflows/frontend.yml` (CI checks/build; optional Playwright/Docker steps) and
  document release/tag plan; update root README and docs/operations release notes only when
  implemented/verified.
- Update frontend docs statuses, final setup instructions, known limitations and backend gaps;
  ensure no claims exceed observed results.

**Dependencies:** M5–M7.

**Deliverables:** Production Docker image and nginx config, Compose/K8s/CI configs, verified build
and deployment notes, updated docs.

**Acceptance criteria:**
- Docker image builds; container runs non-root; `/healthz` returns 200; deep-link refresh serves
  SPA; security headers present; CSP violations checked.
- Compose and Kubernetes (if cluster available) serve login and a basic API call through gateway
  with configured CORS origin; observed results recorded, failures documented.
- CI workflow runs typecheck/lint/tests/build successfully on PR (when infrastructure exists).
- Security checklist completed; dependency audit reviewed; no secrets in bundle/repo.
- All docs updated; known gaps/limitations stated honestly.

**Testing requirements:** Re-run typecheck/lint/tests/build; container smoke (HTTP headers, deep
link, `/healthz`, static asset caching); Compose/K8s smoke against local backend; optionally
Playwright smoke on deployed URL; record actual observed results only.

**Potential risks:** Build-time env per environment; CORS origin mismatch in deployment; CSP
blocking app resources (verify console); GitHub Actions/K8s external constraints (state clearly
what was not verified); image/base tag availability.

**Definition of Done:** Deployable artifact and configs verified locally as far as environment
allows; CI configured; security/performance results recorded; roadmap/docs accurate; any external
unverified item clearly listed.

**Verified results (measured 2026-12-17):**
- Latest `npm run build` (after the review fixes): passed in 6.87 s. Route pages are separate lazy
  chunks (for example `DashboardPage-*.js` 10.00 kB, `ExceptionDetailPage-*.js` 14.04 kB, gzip
  4.49 kB). Two shared chunks are larger than Vite's 500 kB warning limit: `index-*.js` 701.57 kB
  (gzip 224.96 kB) and `components-*.js` 455.94 kB (gzip 130.45 kB); CSS is 38.60 kB (gzip
  9.93 kB). The earlier build split out a 86.08 kB `coerce-*.js` chunk (index was 613.99 kB, gzip
  199.90 kB); Rollup merged it into `index` after the review edits, so the total gzip size is about
  the same. The warning is recorded and not hidden.
- Security checks: `dangerouslySetInnerHTML` absent (grep count 0); no `console.log` in `src`
  (excluding tests); no `.map` files in `dist/`; `npm audit --omit=dev` reported 0 vulnerabilities;
  `localStorage` is used only for theme preference and recent browser ids, never tokens.
- Docker: `docker build --build-arg VITE_API_BASE_URL=http://localhost:8080 -t
  finflow/frontend:0.1.0-SNAPSHOT frontend` succeeded (Docker 29.10.1). The container ran as
  `uid=101(nginx)`; `GET /healthz` returned 200 `ok`; `GET /` returned 200 with CSP, nosniff,
  Referrer-Policy, Permissions-Policy, X-Frame-Options and `Cache-Control: no-cache, no-store,
  must-revalidate`; deep link `/transactions/<uuid>` returned 200 `text/html`; a hashed asset returned
  200 with `Cache-Control: public, max-age=31536000, immutable`.
- Full Compose stack (frontend + gateway + five backend services + PostgreSQL + Kafka + Redis +
  Ollama) started; all six service readiness endpoints returned 200. Gateway API smoke passed
  (`TXN-CBFFD9DE6DFC49ED` settled `SUCCESS`). CORS preflight from `http://localhost:5173` returned
  200. The 17-step live browser run passed (details in M7); the stale gateway image was rebuilt
  from the latest source because its CORS commit was newer than the local image.
- Kubernetes: `infrastructure/kubernetes/frontend.yaml` (Deployment, Service, Ingress) and
  `CORS_ALLOWED_ORIGINS` in `configmap.yaml` were added; not applied to a cluster (no cluster smoke).
- CI: `.github/workflows/frontend.yml` was added; it has not run on GitHub Actions yet.
- Frontend image rebuilt after the E2E fixes (`font-src 'self' data:` in CSP; admin rebuild timeout)
  and used for the final live run; `/healthz` returned 200 `ok` and the CSP header included
  `font-src 'self' data:`. Container smoke checks stayed green (root 200, deep link 200, hashed
  asset immutable cache, missing asset 404, `uid=101(nginx)`).
- Not verified: minikube deployment and ingress TLS, GitHub Actions frontend workflow run, a
  disallowed CORS origin, and separate network-log audit of external requests.

**Complexity:** M.

---

## Master execution roadmap (task list)

Statuses use only: Not Started, In Progress, Blocked, Completed. Priority: Critical, High, Medium,
Low. Dependencies are task IDs (or `—`). M0–M2 tasks are Completed as documentation/design. All
others are Not Started unless marked Blocked (external backend gap).

### M0 — Backend analysis

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M0-01 | Read backend docs, AGENTS rules, ADRs, controllers, DTOs, security configs and limits | Critical | Completed | — |
| FE-M0-02 | Build endpoint inventory with roles, DTOs, validation, pagination, errors, headers | Critical | Completed | FE-M0-01 |
| FE-M0-03 | Map backend capabilities/workflows to screens and components | High | Completed | FE-M0-02 |
| FE-M0-04 | Record integration gaps/inconsistencies G1–G18 with workarounds/backend requests | High | Completed | FE-M0-02 |
| FE-M0-05 | Derive requirements for auth, roles, API client, errors, states, uploads, precision | High | Completed | FE-M0-03, FE-M0-04 |

### M1 — Technology selection and architecture

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M1-01 | Evaluate and select framework, language, build tool with alternatives/trade-offs | Critical | Completed | FE-M0-05 |
| FE-M1-02 | Select styling/UI system, state/query/forms, tables/charts, testing, deployment tools | High | Completed | FE-M1-01 |
| FE-M1-03 | Define architecture layers, data/error/auth flows, module boundaries | High | Completed | FE-M1-02 |
| FE-M1-04 | Design feature-oriented folder structure and naming conventions | High | Completed | FE-M1-03 |
| FE-M1-05 | Write ADRs FE-0001 to FE-0008 and docs index | Medium | Completed | FE-M1-04 |

### M2 — UI/UX and design system

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M2-01 | Design app shell, sidebar/header/footer, auth layout, mobile drawer | High | Completed | FE-M1-03 |
| FE-M2-02 | Design all pages with purpose, data mapping, actions, states, responsive behavior | Critical | Completed | FE-M0-03, FE-M2-01 |
| FE-M2-03 | Define design tokens (light/dark colours, typography, spacing, radius, motion) | High | Completed | FE-M2-02 |
| FE-M2-04 | Specify reusable component behaviors, states and accessibility requirements | High | Completed | FE-M2-03 |
| FE-M2-05 | Define route/page map, navigation groups and role visibility | High | Completed | FE-M2-02 |

### M3 — Frontend foundation

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M3-01 | Initialize Vite React TS project, strict tsconfig, scripts, `.env.example`, `.gitignore` | Critical | Completed | FE-M1-05 |
| FE-M3-02 | Verify and install pinned dependencies (React 19, Router 7, TanStack Query/Table, Axios, RHF/Zod, Tailwind 4, Radix/shadcn, Recharts, sonner, Lucide) | Critical | Completed (lockfile committed) | FE-M3-01 |
| FE-M3-03 | Configure ESLint 9 flat config, Prettier, jsx-a11y, editor config | High | Completed | FE-M3-01 |
| FE-M3-04 | Configure Vitest + jsdom + RTL setup, render helper, MSW server/base handlers | High | Completed | FE-M3-02 |
| FE-M3-05 | Configure Playwright config and E2E folder skeleton | Medium | Completed (config + mocked Playwright suite run) | FE-M3-02 |
| FE-M3-06 | Implement app bootstrap, providers (QueryClient/theme/toaster), router skeleton, error boundary | Critical | Completed | FE-M3-02 |
| FE-M3-07 | Implement AuthLayout and AppLayout shell (sidebar/header/footer, mobile drawer, skip link, breadcrumbs) | Critical | Completed | FE-M3-06 |
| FE-M3-08 | Implement design tokens/styles light+dark and theme store/toggle | High | Completed | FE-M3-06 |
| FE-M3-09 | Build UI primitives (button, inputs, form field, card, badge, dialogs, dropdown, tabs, table, alert, skeleton, tooltip, checkbox, switch, sheet) | High | Completed | FE-M3-08 |
| FE-M3-10 | Build common components (PageHeader, DataTable, PaginationBar, states, StatusBadge, Money, DateTime, JsonViewer, CopyButton, FileUpload, ChartContainer, FilterBar, ConfirmDialog) | High | Completed | FE-M3-09 |
| FE-M3-11 | Add shared component unit/component tests and verify typecheck/lint/build/dev server | High | Completed | FE-M3-04, FE-M3-10 |
| FE-M3-12 | Add 404/403 pages and route error presentation | Medium | Completed | FE-M3-07 |

### M4 — Authentication and core infrastructure

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M4-01 | Implement typed env config, endpoint constants, validation helpers and `/api/v1` base client | Critical | Completed | FE-M3-11 |
| FE-M4-02 | Implement Axios interceptors: bearer injection, correlation id capture, error normalizer, timeouts, multipart handling | Critical | Completed | FE-M4-01 |
| FE-M4-03 | Implement token storage (memory access, sessionStorage refresh), JWT display decode, role helpers | Critical | Completed | FE-M4-01 |
| FE-M4-04 | Implement single-flight refresh queue, one replay, auth endpoint exclusions, bootstrap refresh, expiry handling | Critical | Completed | FE-M4-02, FE-M4-03 |
| FE-M4-05 | Implement auth store and logout flow (clear cache/session even on 503) | Critical | Completed | FE-M4-04 |
| FE-M4-06 | Build login page/form with validation, error mapping, session-expired notice, safe `from` redirect | High | Completed | FE-M4-05, FE-M3-09 |
| FE-M4-07 | Implement `RequireAuth`, `RequireRole` guards and wire full route tree/lazy pages placeholders | Critical | Completed | FE-M4-05, FE-M3-07 |
| FE-M4-08 | Implement global error/cooldown helpers (429 Retry-After hook, status message mapping, field error mapping) | High | Completed | FE-M4-02 |
| FE-M4-09 | Implement user menu (username/roles, logout confirm/feedback) and navigation metadata | Medium | Completed | FE-M4-05, FE-M3-07 |
| FE-M4-10 | Add M4 tests: login, bootstrap, refresh single-flight, logout failure, guards, error/role/security checks | High | Completed | FE-M4-06, FE-M4-07, FE-M4-08 |

### M5 — Core feature implementation

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M5-01 | Transactions API/hooks/types/schemas + MSW handlers/fixtures | Critical | Completed | FE-M4-10 |
| FE-M5-02 | Transaction create page (idempotency key lifecycle, validation, 201/200/network retry, error mapping) | Critical | Completed | FE-M5-01 |
| FE-M5-03 | Transaction list page (URL filters status/customerId/createdFrom/createdTo, pagination, table, states) | Critical | Completed | FE-M5-01 |
| FE-M5-04 | Transaction detail page (facts, events timeline, polling, cancel/refund dialogs, 409 refetch) | Critical | Completed | FE-M5-01 |
| FE-M5-05 | Payment API/hooks/types + lookup page (UUID, recent browser ids) + detail (attempts, retry, 503/409 states) | High | Completed | FE-M4-10 |
| FE-M5-06 | Reconciliation API/hooks/types/schemas + MSW handlers/fixtures (settlement, batch, exceptions, insights) | Critical | Completed | FE-M4-10 |
| FE-M5-07 | Settlement upload page (CSV dropzone, source/date, 5MB hint, 201/200, recent batches, batch lookup, CSV help) | Critical | Completed | FE-M5-06 |
| FE-M5-08 | Batch results page (summary, findings chart/table, matchStatus filter, pagination, run action, exceptions link) | Critical | Completed | FE-M5-06 |
| FE-M5-09 | Exceptions queue page (filters/URL, pagination, table, insights strip, empty/error/loading) | Critical | Completed | FE-M5-06 |
| FE-M5-10 | Exception detail page (facts card, assign/unassign, resolve, ignore, reopen dialogs, 409 refetch) | Critical | Completed | FE-M5-06 |
| FE-M5-11 | AI API/hooks/types/schemas + InvestigationPanel on exception detail (degraded/cached, timeout, plain text, sources) | Critical | Completed | FE-M5-10 |
| FE-M5-12 | AI Assistant page (preset/free questions, days, deterministic answer + insights) + knowledge search | High | Completed | FE-M5-06, FE-M5-11 |
| FE-M5-13 | Live contract check against local backend/minikube for all endpoints; resolve G6 amount format and G17 rebuild status; record observed results | High | Completed (live check 2026-12-17 UTC; G6 backend gap remains, G17 returned COMPLETED) | FE-M5-02..FE-M5-12 |
| FE-M5-14 | Notifications list/detail (filters, pagination, read-only, plain text, links) | Medium | Completed | FE-M4-10 |
| FE-M5-15 | AI Knowledge page (search for O/A; upload for ADMIN: PDF/text, roles, 2MB, 409/400 handling) | High | Completed | FE-M5-12 |
| FE-M5-16 | Admin operations page (outbox requeue owner mapping, DLT replay all four consumer mappings, rebuild, confirm dialogs, result panels) | High | Completed | FE-M4-07 |
| FE-M5-17 | Dashboard page (KPI cards from real data, recent transactions/notifications, open exceptions preview, quick actions, question strip) | High | Completed | FE-M5-03, FE-M5-09, FE-M5-11, FE-M5-14 |
| FE-M5-18 | Page-level accessibility/responsive pass and states for all M5 pages; document titles/breadcrumbs | High | Completed | FE-M5-01..FE-M5-17 |
| FE-M5-19 | Feature tests for all M5 flows/failure states per TESTING_STRATEGY matrix | High | Completed | FE-M5-01..FE-M5-18 |

### M6 — Advanced features and visualizations

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M6-01 | Dashboard exception charts (severity mix, category change this vs previous window) with table alternatives | Medium | Completed | FE-M5-17 |
| FE-M6-02 | Insights page charts/cards/details + days selector + AI question/insights view | Medium | Completed | FE-M5-12 |
| FE-M6-03 | Batch findings visualization and results table polish | Medium | Completed | FE-M5-08 |
| FE-M6-04 | Event/attempt timeline polish: JSON viewer copy/search, published/unpublished hint, polling controls | Medium | In Progress | FE-M5-04, FE-M5-05 |
| FE-M6-05 | AI answer presentation polish (facts/hypotheses separation, badges, sources, slow hint, copy) | Medium | Completed | FE-M5-11 |
| FE-M6-06 | Table UX refinements: sticky header/first column, tooltips, filter chips, page-size selection, keyboard row links | Medium | In Progress | FE-M5-03, FE-M5-09, FE-M5-14 |
| FE-M6-07 | Admin result/confirmation UX polish | Low | Completed | FE-M5-16 |
| FE-M6-08 | Chart/table/empty-state tests and accessibility summary verification | Medium | Completed | FE-M6-01, FE-M6-02, FE-M6-03 |

### M7 — Testing and quality assurance

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M7-01 | Close unit/component test gaps; meet coverage targets; enforce thresholds in CI config | High | Completed | FE-M5-19, FE-M6-08 |
| FE-M7-02 | Ensure MSW contract fixture coverage for every endpoint and Zod fixture validation tests | High | Completed | FE-M5-13 |
| FE-M7-03 | Playwright E2E priority journey suite (auth/roles, transactions, reconciliation, AI degraded, notifications, admin, 429/503) | High | Completed (34 mocked tests pass; live browser flow covered by a temporary script) | FE-M5-19 |
| FE-M7-04 | Playwright `@live` smoke suite against local backend accounts env; document how to run | Medium | Not Started (live stack check ran with a temporary script; no committed `@live` spec yet) | FE-M5-13 |
| FE-M7-05 | Automated axe scans on routes/states; fix serious/critical issues; manual keyboard/focus/screen-reader checks | High | In Progress (axe pass clean; manual checks not done) | FE-M5-18 |
| FE-M7-06 | Responsive checks 375/768/1024/1280 + zoom/reflow + motion preference fixes | High | In Progress (4 widths pass; zoom/reflow and motion preference not checked) | FE-M5-18 |
| FE-M7-07 | Cross-browser smoke (Chromium required; Firefox/WebKit optional) | Low | In Progress (Chromium desktop + Pixel 7 pass; Firefox/WebKit not run) | FE-M7-03 |
| FE-M7-08 | Full verification run; record actual measured test/coverage/axe/build results; fix or document defects | High | Completed (live run recorded; two defects fixed; manual/cross-browser items remain in FE-M7-05..07) | FE-M7-01..FE-M7-07 |

### M8 — Optimization and production readiness

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| FE-M8-01 | Bundle/route/chart optimization; remove production console logs; measure build output and record only measured sizes | Medium | Completed | FE-M7-08 |
| FE-M8-02 | Security review against SECURITY.md checklist; dependency audit; CSP/header verification; no-secret scan | High | Completed | FE-M7-08 |
| FE-M8-03 | Create Dockerfile (Node 22 build -> nginx-unprivileged) and nginx.conf (SPA fallback, healthz, caching, security headers); .dockerignore | High | Completed | FE-M8-02 |
| FE-M8-04 | Build/run container locally; verify non-root, `/healthz`, deep-link refresh, headers, CSP; record results | High | Completed | FE-M8-03 |
| FE-M8-05 | Add Compose `frontend` service and verify against local Compose backend (port 5173, CORS origin) | Medium | Completed (live 17-step browser run through gateway; CORS preflight 200) | FE-M8-04 |
| FE-M8-06 | Add Kubernetes Deployment/Service/Ingress/probes/resources; set gateway CORS_ALLOWED_ORIGINS; verify on minikube if available | Medium | In Progress | FE-M8-04 |
| FE-M8-07 | Add `.github/workflows/frontend.yml` (typecheck/lint/test/build; optional E2E/Docker steps) | Medium | Completed | FE-M7-08, FE-M8-03 |
| FE-M8-08 | Update README/docs/release notes/roadmap with verified statuses and known limitations; no unverified claims | Medium | Completed | FE-M8-04..FE-M8-07 |

### Backend gap follow-ups (not frontend code; track until resolved)

| Task ID | Description | Priority | Status | Dependencies |
|---|---|---|---|---|
| BE-GAP-01 | Request backend pagination doc fix (`items/page/size/...`, remove `sort` claim) and investigation `verifiedFacts` doc correction | Low | Blocked (needs backend docs owner) | FE-M0-04 |
| BE-GAP-02 | Request payment lookup/list (`GET /payments?transactionId=`) and/or `paymentId` in transaction response/events | Medium | Blocked (needs backend) | FE-M0-04 |
| BE-GAP-03 | Request settlement batch list and knowledge document/investigation/audit list endpoints | Low | Blocked (needs backend) | FE-M0-04 |
| BE-GAP-04 | Resolve REST money precision: accept/emit decimal strings or document safe range; fix API docs on cancel/assignment/PDF/webhook roles | Medium | Blocked (needs backend) | FE-M0-04 |
| BE-GAP-05 | Confirm exact projection rebuild status enum and verify `QuestionRequest.days` validation note | Low | In Progress (live rebuild returned `COMPLETED`; `days` validation note not rechecked) | FE-M5-13 |

## Sequencing notes

- M3 and M4 can partly overlap with M2 refinements, but auth client/guards must be stable before
  M5 pages.
- M5 features can be built in parallel slices (transactions, reconciliation, AI, notifications,
  admin) once M4 API/auth shell is ready, but all share the same shared components and contract
  fixtures.
- Write tests alongside each feature; M7 is a closure/hardening milestone, not the first time tests
  are written.
- Do not start M8 container/CI claims before the artifact exists and commands are run. Update
  statuses and measured results in this file only when verified.
