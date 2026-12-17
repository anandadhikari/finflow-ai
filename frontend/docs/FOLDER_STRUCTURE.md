# Frontend Folder Structure

Date: 2026-12-17. Status: project files, shell, shared components, test tooling, feature folders,
Dockerfile/Nginx, Compose/K8s configs, CI workflow and the mocked Playwright smoke suite exist.
Feature folders use compact `features/<name>/{types,schemas,api,hooks}.ts` files instead of the
exact file-by-file layout shown below.
The goal is a feature-based structure where a new feature adds one folder under `features/`, one
group of pages under `pages/`, and one route entry in `src/app/router.tsx`, without changing
shared layers.

## 1. Top-level tree

```
frontend/
├── README.md                     # overview, setup, docs index, current status
├── docs/                         # architecture and planning documents (this folder)
├── index.html                    # Vite HTML shell; lang, meta, theme bootstrapping
├── package.json                  # scripts and dependencies
├── package-lock.json             # committed lockfile; CI uses npm ci
├── tsconfig.json                 # TypeScript project references / base
├── tsconfig.app.json             # app compiler options (strict), path alias @/
├── tsconfig.node.json            # Vite/Vitest config typing
├── vite.config.ts                # React, Tailwind plugin, alias, build config
├── vitest.config.ts              # jsdom environment, setup file, coverage config
├── playwright.config.ts          # E2E projects, base URL, trace/screenshot rules
├── eslint.config.js              # ESLint 9 flat config (TS, hooks, jsx-a11y)
├── .prettierrc.json              # formatting rules
├── .prettierignore
├── .editorconfig
├── .env.example                  # documented VITE_* variables (no secrets)
├── .gitignore                    # node_modules, dist, coverage, playwright-report, .env.local
├── Dockerfile                    # multi-stage Node build -> Nginx unprivileged runtime
├── nginx.conf                    # SPA fallback, caching, security headers, /healthz
├── public/
│   ├── favicon.svg               # app icon
│   └── robots.txt                # disallow indexing for internal ops console
├── src/
│   ├── main.tsx                  # React root mount, imports styles
│   ├── vite-env.d.ts             # Vite env typing
│   ├── app/
│   │   ├── App.tsx               # providers + RouterProvider
│   │   ├── providers.tsx         # QueryClientProvider, Toaster, Theme effect
│   │   ├── router.tsx            # route tree, lazy page imports, error boundaries
│   │   ├── error-boundary.tsx    # route/render error boundary with reload/home
│   │   └── bootstrap.ts          # session restore before protected routes render
│   ├── layouts/
│   │   ├── AppLayout.tsx         # sidebar + header + content + footer shell
│   │   ├── AuthLayout.tsx        # centered login layout
│   │   └── RootErrorLayout.tsx   # full-page fatal/404/403 presentation
│   ├── pages/                    # route components composed from feature pieces
│   │   ├── LoginPage.tsx
│   │   ├── DashboardPage.tsx
│   │   ├── transactions/
│   │   │   ├── TransactionListPage.tsx
│   │   │   ├── TransactionCreatePage.tsx
│   │   │   └── TransactionDetailPage.tsx
│   │   ├── payments/
│   │   │   ├── PaymentLookupPage.tsx
│   │   │   └── PaymentDetailPage.tsx
│   │   ├── reconciliation/
│   │   │   ├── SettlementUploadPage.tsx
│   │   │   ├── BatchResultsPage.tsx
│   │   │   ├── ExceptionListPage.tsx
│   │   │   ├── ExceptionDetailPage.tsx
│   │   │   └── InsightsPage.tsx
│   │   ├── notifications/
│   │   │   ├── NotificationListPage.tsx
│   │   │   └── NotificationDetailPage.tsx
│   │   ├── ai/
│   │   │   ├── AssistantPage.tsx     # aggregate questions + knowledge search
│   │   │   └── KnowledgePage.tsx     # admin upload + search
│   │   ├── admin/
│   │   │   └── OperationsPage.tsx    # outbox requeue, DLT replay, rebuild
│   │   ├── ForbiddenPage.tsx
│   │   └── NotFoundPage.tsx
│   ├── features/                 # domain modules; each owns api/hooks/schemas/components/types
│   │   ├── auth/
│   │   │   ├── api/auth.api.ts
│   │   │   ├── schemas/login.schema.ts
│   │   │   ├── hooks/useLogin.ts, useLogout.ts, useSessionBootstrap.ts
│   │   │   ├── components/LoginForm.tsx, UserMenu.tsx, SessionExpiredNotice.tsx
│   │   │   └── index.ts
│   │   ├── dashboard/
│   │   │   ├── api/dashboard.queries.ts   # composes public feature hooks; no new backend calls
│   │   │   ├── components/KpiCards.tsx, SeverityChart.tsx, CategoryChangeChart.tsx,
│   │   │   │            RecentTransactionsCard.tsx, RecentNotificationsCard.tsx,
│   │   │   │            OpenHighExceptionsCard.tsx, QuickActions.tsx
│   │   │   └── index.ts
│   │   ├── transactions/
│   │   │   ├── api/transactions.api.ts
│   │   │   ├── hooks/useTransactions.ts, useTransactionMutations.ts
│   │   │   ├── schemas/createTransaction.schema.ts, transactionFilters.schema.ts
│   │   │   ├── types/transaction.types.ts
│   │   │   ├── components/TransactionFilters.tsx, TransactionTable.tsx,
│   │   │   │            TransactionStatusBadge.tsx, TransactionSummaryCard.tsx,
│   │   │   │            EventTimeline.tsx, CancelTransactionDialog.tsx,
│   │   │   │            RefundTransactionDialog.tsx
│   │   │   └── index.ts
│   │   ├── payments/
│   │   │   ├── api/payments.api.ts
│   │   │   ├── hooks/usePayment.ts, useRetryPayment.ts
│   │   │   ├── types/payment.types.ts
│   │   │   ├── components/PaymentSummaryCard.tsx, PaymentAttemptTimeline.tsx,
│   │   │   │            PaymentLookupForm.tsx, RetryPaymentDialog.tsx
│   │   │   └── index.ts
│   │   ├── reconciliation/
│   │   │   ├── api/reconciliation.api.ts
│   │   │   ├── hooks/ exceptions/ batches/ insights/
│   │   │   ├── schemas/uploadSettlement.schema.ts, exceptionActions.schema.ts,
│   │   │   │         exceptionFilters.schema.ts
│   │   │   ├── types/reconciliation.types.ts
│   │   │   ├── components/SettlementUploadForm.tsx, BatchSummaryCard.tsx,
│   │   │   │            FindingsBarChart.tsx, ResultsTable.tsx, ExceptionFilters.tsx,
│   │   │   │            ExceptionTable.tsx, ExceptionFactsCard.tsx,
│   │   │   │            AssignExceptionDialog.tsx, ResolveExceptionDialog.tsx,
│   │   │   │            IgnoreExceptionDialog.tsx, ReopenExceptionDialog.tsx,
│   │   │   │            ExceptionInsightsCards.tsx, InsightsCharts.tsx,
│   │   │   │            RecentBatchesCard.tsx
│   │   │   └── index.ts
│   │   ├── notifications/
│   │   │   ├── api/notifications.api.ts
│   │   │   ├── hooks/useNotifications.ts
│   │   │   ├── types/notification.types.ts
│   │   │   ├── components/NotificationFilters.tsx, NotificationTable.tsx,
│   │   │   │            NotificationStatusBadge.tsx, NotificationDetailCard.tsx
│   │   │   └── index.ts
│   │   ├── ai/
│   │   │   ├── api/ai.api.ts
│   │   │   ├── hooks/useInvestigation.ts, useAskQuestion.ts, useKnowledgeSearch.ts,
│   │   │   │        useKnowledgeUpload.ts
│   │   │   ├── schemas/investigation.schema.ts, question.schema.ts,
│   │   │   │         knowledge.schema.ts
│   │   │   ├── types/ai.types.ts
│   │   │   ├── components/InvestigationPanel.tsx, InvestigationAnswerCard.tsx,
│   │   │   │            DegradedBanner.tsx, QuestionPresets.tsx, QuestionResult.tsx,
│   │   │   │            KnowledgeSearchForm.tsx, KnowledgeSearchResults.tsx,
│   │   │   │            KnowledgeUploadForm.tsx
│   │   │   └── index.ts
│   │   ├── admin/
│   │   │   ├── api/admin.api.ts
│   │   │   ├── hooks/useAdminOperations.ts
│   │   │   ├── schemas/requeue.schema.ts, replay.schema.ts
│   │   │   ├── types/admin.types.ts
│   │   │   ├── components/OutboxRequeueCard.tsx, DltReplayCard.tsx,
│   │   │   │            ProjectionRebuildCard.tsx, OperationResultPanel.tsx,
│   │   │   │            ConfirmDangerDialog.tsx
│   │   │   └── index.ts
│   │   └── index.ts              # optional feature registry if needed; no circular imports
│   ├── components/
│   │   ├── ui/                   # shadcn-style primitives (copied, owned by repo)
│   │   │   ├── button.tsx, input.tsx, textarea.tsx, select.tsx, checkbox.tsx,
│   │   │   ├── label.tsx, form.tsx, field-error.tsx, card.tsx, badge.tsx,
│   │   │   ├── dialog.tsx, alert-dialog.tsx, sheet.tsx, dropdown-menu.tsx,
│   │   │   ├── tabs.tsx, tooltip.tsx, table.tsx, skeleton.tsx, alert.tsx,
│   │   │   ├── separator.tsx, progress.tsx, switch.tsx, toggle.tsx
│   │   ├── common/
│   │   │   ├── PageHeader.tsx      # title, description, actions, breadcrumb slot
│   │   │   ├── DataTable.tsx      # TanStack Table wrapper + loading/empty/error slots
│   │   │   ├── PaginationBar.tsx  # page/size controls, total text, URL sync helper
│   │   │   ├── LoadingState.tsx, EmptyState.tsx, ErrorState.tsx, ForbiddenState.tsx
│   │   │   ├── StatusBadge.tsx    # icon + text + tone (not colour-only)
│   │   │   ├── Money.tsx, DateTime.tsx, UuidText.tsx, CopyButton.tsx
│   │   │   ├── JsonViewer.tsx     # collapsible safely rendered JSON
│   │   │   ├── ConfirmDialog.tsx, FilterBar.tsx, SectionCard.tsx, KeyValueList.tsx
│   │   │   ├── InlineBanner.tsx, FieldHint.tsx, CharacterCount.tsx
│   │   │   └── ChartContainer.tsx # responsive wrapper + empty/accessible table fallback
│   ├── lib/
│   │   ├── api/
│   │   │   ├── client.ts          # Axios instance, timeout, interceptors
│   │   │   ├── refresh.ts         # single-flight refresh + queued retry
│   │   │   ├── errors.ts          # ApiError type, normalizer, field error mapper
│   │   │   ├── endpoints.ts       # path constants for all endpoints
│   │   │   └── query-client.ts    # default stale/retry options
│   │   ├── auth/
│   │   │   ├── tokens.ts          # read/write/clear sessionStorage refresh token
│   │   │   ├── jwt.ts             # decode payload for display only (no verification claim)
│   │   │   └── roles.ts           # hasRole/hasAnyRole helpers
│   │   ├── config/
│   │   │   ├── env.ts             # typed VITE_API_BASE_URL, limits
│   │   │   └── app.ts             # app name, version (from package), support hints
│   │   ├── utils/
│   │   │   ├── cn.ts              # clsx + tailwind-merge
│   │   │   ├── format.ts          # money/date/number/duration/bytes formatters (Intl)
│   │   │   ├── validation.ts      # shared patterns (UUID, currency, source, etc.)
│   │   │   ├── search-params.ts   # URL filter parsing/serialization
│   │   │   ├── retry-after.ts     # 429 header parsing
│   │   │   └── idempotency.ts     # generate/persist per form intent key
│   │   └── constants/
│   │       ├── navigation.ts      # nav groups, routes, role rules, icons
│   │       ├── enums.ts           # status/category/severity option labels & tones
│   │       └── limits.ts          # client-side limits mirroring backend validation
│   ├── hooks/
│   │   ├── useDebouncedValue.ts
│   │   ├── useDocumentTitle.ts
│   │   ├── useMediaQuery.ts
│   │   ├── useCopyToClipboard.ts
│   │   └── useCooldown.ts         # 429 Retry-After countdown
│   ├── stores/
│   │   ├── auth-store.ts          # session info, roles, access token (memory)
│   │   └── ui-store.ts            # theme, sidebar state (persist only these prefs)
│   ├── types/
│   │   ├── api.ts                 # ApiErrorResponse, PageResponse<T>, TokenClaims
│   │   └── common.ts              # UUID alias, role names, sort/page helpers
│   ├── styles/
│   │   ├── globals.css            # Tailwind import, base layer, focus/skip-link
│   │   ├── tokens.css             # CSS variables for light/dark tokens
│   │   └── animations.css         # minimal transitions + prefers-reduced-motion
│   ├── test/
│   │   ├── setup.ts               # jest-dom, MSW lifecycle, matchMedia polyfill
│   │   ├── render.tsx             # RTL render with QueryClient/Router/theme helpers
│   │   ├── mocks/
│   │   │   ├── server.ts          # MSW node server
│   │   │   ├── handlers/          # per-feature handlers matching real API shapes
│   │   │   └── data/              # fixtures (no real PII/secrets)
│   │   └── fake-token.ts          # unsigned/base64 test claim builder for display tests
│   └── assets/
│       ├── logo.svg               # FinFlow mark
│       └── fonts/                 # optional self-hosted woff2 (if not @fontsource)
├── e2e/
│   ├── fixtures/                  # Playwright auth storage state builder, test users (env)
│   ├── specs/                     # journeys: auth, transactions, reconciliation, ai, admin
│   └── smoke/                     # live-backend smoke tests (tagged, not PR default)
└── tests/
    └── schemas.test.ts?           # optional cross-cutting tests; prefer colocated feature tests
```

## 2. Directory responsibilities in detail

| Path | Responsibility | Rules |
|---|---|---|
| `src/app/` | Application composition and providers | No business logic; only wiring, router, error boundary |
| `src/layouts/` | Structural shells | Layouts render `<Outlet/>`; no fetching except maybe session restore in provider |
| `src/pages/` | Route targets | Thin composition; read params, set document title; no raw Axios; keep under ~150 lines when possible |
| `src/features/<name>/api/` | Typed API functions for one feature | Pure async functions using shared `apiClient`; return typed DTOs; no React |
| `src/features/<name>/hooks/` | TanStack Query hooks and mutations | Query keys; staleTime/polling; invalidation; no UI |
| `src/features/<name>/schemas/` | Zod form/filter schemas | Mirror backend validation limits; messages match action labels |
| `src/features/<name>/components/` | Feature UI pieces | Presentational + feature hooks; accessible; no cross-feature private imports |
| `src/features/<name>/types/` | Feature DTOs/enums | Must match backend JSON exactly; record doc mismatch comments where relevant |
| `src/components/ui/` | Accessible UI primitives | Styling only via tokens/utilities; no feature imports; every component has tests if complex |
| `src/components/common/` | Reusable app-wide patterns | Generic props; no feature knowledge; tests for DataTable, states, Money, DateTime |
| `src/lib/api/` | Transport, auth interceptors, error normalization | No React imports; testable with mocked adapter/MSW |
| `src/lib/auth/` | Token helpers and role checks | `jwt.ts` decodes for display only; never claims signature verification |
| `src/lib/config/` | Env parsing and constants | Validate `VITE_API_BASE_URL`; no secrets possible in VITE vars |
| `src/lib/utils/` | Pure helpers | Deterministic and unit tested |
| `src/lib/constants/` | Navigation, labels, limits | Single source for status labels/tones and validation limits |
| `src/hooks/` | Cross-feature React hooks | No feature imports |
| `src/stores/` | Global client state | Only auth session + UI prefs; never server cache |
| `src/styles/` | Design tokens and global CSS | All colours from tokens; light/dark via `.dark` on `<html>` |
| `src/test/` | Test infrastructure and fixtures | Handlers use exact API shapes (`items/page/size/...`); fixtures anonymized |
| `e2e/` | Playwright tests | No real production data; live smoke uses local seeded accounts |
| `docs/` | Architecture/planning docs | Update docs with non-trivial decisions; ADRs for architecture changes |

## 3. Naming conventions

- React components and pages: `PascalCase.tsx`; one component per file; export named, default export
  only for lazy route pages if needed.
- Hooks: `useThing.ts` exporting `useThing`; API functions `verbNoun` (`getTransactions`,
  `createTransaction`, `resolveException`).
- Schemas: `camelCase.schema.ts`, exported `thingSchema` and inferred types.
- Query keys: exported key factories `transactionKeys.list(filters)` in feature hooks.
- Tests: colocated as `Thing.test.tsx` beside source for unit/component; integration tests in
  `features/<name>/__tests__/` only if many; E2E in `e2e/specs/`.
- Imports: use `@/` alias for `src/*`; relative imports only within the same folder; no deep
  imports into another feature.

## 4. Evolution rules

- Add a feature by creating `features/<name>/` with the same subfolders, `pages/<name>/` route
  pages, navigation entry and route entry. Do not add feature code to `components/common`.
- Promote a component to `components/common` only when at least two features use the same generic
  component with no feature-specific API call.
- Keep API endpoints in `lib/api/endpoints.ts` and feature `api` files; never inline URLs in
  components.
- Never add a dependency without checking `TECH_STACK.md` and adding/updating an ADR when it changes
  architecture.
