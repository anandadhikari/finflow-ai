# Routing and Navigation

Date: 2026-12-17. Status: planned for M3. Router: React Router 7 (`createBrowserRouter`,
`RouterProvider`). Pages are lazy-loaded. All authenticated pages render inside `AppLayout`; login
uses `AuthLayout`.

## 1. Route table

| Path | Page component | Layout | Access | URL query parameters | Nav item |
|---|---|---|---|---|---|
| `/` | redirect -> `/dashboard` (or `/login` if signed out) | — | any | — | — |
| `/login` | `LoginPage` | `AuthLayout` | public (signed-in users redirect to `/dashboard` or `?from=`) | `reason=session-expired` | — |
| `/dashboard` | `DashboardPage` | `AppLayout` | `OPERATOR`, `ADMIN` | `days=7|30|90` (optional, default 7) | Overview / Dashboard |
| `/transactions` | `TransactionListPage` | `AppLayout` | O/A | `status`, `customerId`, `createdFrom`, `createdTo`, `page`, `size` | Payments / Transactions |
| `/transactions/new` | `TransactionCreatePage` | `AppLayout` | O/A | none | (from Transactions) |
| `/transactions/:id` | `TransactionDetailPage` | `AppLayout` | O/A | none (auto refresh hint) | (row link) |
| `/payments` | `PaymentLookupPage` | `AppLayout` | O/A | none (input local) | Payments / Payments |
| `/payments/:id` | `PaymentDetailPage` | `AppLayout` | O/A | none | (lookup/link) |
| `/reconciliation/exceptions` | `ExceptionListPage` | `AppLayout` | O/A | `status`, `severity`, `category`, `batchId`, `page`, `size` | Reconciliation / Exceptions |
| `/reconciliation/exceptions/:id` | `ExceptionDetailPage` | `AppLayout` | O/A | `investigate=1` optional to focus AI panel? Keep simple: no query required; optional `question` not stored in URL | (row link) |
| `/reconciliation/settlements` | `SettlementUploadPage` | `AppLayout` | O/A | none | Reconciliation / Settlements |
| `/reconciliation/batches/:id` | `BatchResultsPage` | `AppLayout` | O/A | `matchStatus`, `page`, `size` | (upload/lookup) |
| `/reconciliation/insights` | `InsightsPage` | `AppLayout` | O/A | `days=7|30|90` | Reconciliation / Insights |
| `/ai` | `AssistantPage` | `AppLayout` | O/A | `tab=questions|search` optional; default both sections in one page; keep URL simple | Intelligence / AI Assistant |
| `/ai/knowledge` | `KnowledgePage` | `AppLayout` | O/A (search); upload visible only A | none | Intelligence / Knowledge |
| `/notifications` | `NotificationListPage` | `AppLayout` | O/A | `status`, `page`, `size` | Operations / Notifications |
| `/notifications/:id` | `NotificationDetailPage` | `AppLayout` | O/A | none | (row link) |
| `/admin/operations` | `OperationsPage` | `AppLayout` | `ADMIN` only | none (active tab local or `tab=outbox|replay|rebuild`) | Operations / Admin |
| `/forbidden` | `ForbiddenPage` | `AppLayout` or root | O/A (and fallback) | — | — |
| `/404` / `*` | `NotFoundPage` | root/AppLayout as appropriate | public/any | — | — |

Notes:
- Role guards: `RequireAuth` checks a valid in-memory session (or completes bootstrap refresh); it
  redirects unauthenticated users to `/login?from=<encoded path+search>` and restores that path
  after login if it starts with `/` and is not `/login` (open-redirect safe). `RequireRole` accepts
  `allowedRoles`; if a signed-in user lacks the role, show `/forbidden` (or redirect there) and do
  not render admin content. Backend still enforces `403`.
- ADMIN is treated as a superset for UI navigation: `hasRole` helpers accept `ADMIN` wherever
  `OPERATOR` is accepted. Operators do not see `/admin/operations` or admin knowledge upload.
- Unknown entity ids show a resource-specific 404 inside `AppLayout` when the API returns `404`;
  unknown route paths show `NotFoundPage`.
- Route error boundary: lazy chunk load errors and render errors show the retry/reload panel.
- Document titles: `"<Page> · FinFlow AI"` via `useDocumentTitle`; login `"Sign in · FinFlow AI"`.
- Navigation uses `<NavLink>` with active styling; mobile drawer closes on navigation; breadcrumbs
  derive from route handles/meta plus entity label (e.g. transactionRef once loaded, fallback short
  id). Breadcrumb root is Dashboard.
- Browser history behavior: detail pages replace list filters in history so Back returns to the
  filtered list; filters update URL with `replace: true` for typing/debouncing and `push` for
  Apply/page changes. Use `createSearchParams` helpers; ignore invalid query values and fall back
  to defaults, showing validation/hint if a pasted filter is invalid.

## 2. Navigation model

Sidebar groups and visibility:

```
Overview
  Dashboard                         O/A
Payments
  Transactions                      O/A
    New transaction                 O/A (sub-route, not sidebar top-level)
  Payments                          O/A
Reconciliation
  Exceptions                        O/A
  Settlements                       O/A
  Insights                          O/A
Intelligence
  AI Assistant                      O/A
  Knowledge                         O/A (upload A only)
Operations
  Notifications                     O/A
  Admin operations                  A only
```

- Header: collapse/expand sidebar button, breadcrumbs, theme toggle, user menu with username,
  role badge(s), session notice, "Sign out".
- Quick actions on Dashboard: New transaction (O/A), Upload settlement (O/A), Ask AI assistant
  (O/A).
- Deep links supported for all entities with ids. Lists with filters use query params.
- 404/403 pages include links to Dashboard and relevant lists.

## 3. Route guards and session lifecycle

1. `bootstrap.ts` runs once before protected routes render: reads refresh token from
   `sessionStorage`; if present, calls `POST /api/v1/auth/refresh` (single-flight) to obtain a new
   pair and populate memory session; on `401` clears session and sends to `/login`; on network/`503`
   shows login with a retry notice (no refresh loop).
2. `RequireAuth` renders a full-page loading state during bootstrap; if no session, redirects to
   `/login` preserving destination (except auth callbacks).
3. `RequireRole` checks `authStore.roles`; renders `ForbiddenState`/redirects to `/forbidden` for
   missing role. Never relies on hidden nav alone.
4. Signed-in user visiting `/login` redirects to `from` if safe, else `/dashboard`.
5. Idle sessions: token expiry is handled by API `401` -> refresh; no client-side idle countdown
   logs the user out while the tab is open except when refresh fails. An optional expiry hint in
   user menu reads from `expiresIn`/JWT `exp`.
6. Logout: call API best-effort, clear store and `sessionStorage`, cancel/clear query cache
   (`queryClient.clear()`), navigate `/login` with success/no error (show warning toast if server
   unreachable).

## 4. Page headings and landmarks

- Every page renders one `PageHeader` with `<h1>`, optional description, actions slot and
  breadcrumb. `AppLayout` renders `<a class="skip-link" href="#main">Skip to content</a>`, header,
  nav, `<main id="main" tabIndex={-1}>` and footer.
- After navigation, focus moves to `main` or page `h1` (via `useEffect` on pathname) with screen
  reader announcement; route transitions do not trap focus.
- Dialogs/sheets manage focus via Radix; closing returns focus to trigger.
- Deep-linked filters are reflected as active filter chips; clearing chips updates URL and query.

## 5. Testing routes

- Unit/integration: render pages with `MemoryRouter` and MSW; assert guards redirect, role checks,
  breadcrumbs/title, invalid query fallback, filter URL sync, back navigation state.
- E2E: direct navigation to protected routes signed out -> login redirect -> return; operator
  visiting `/admin/operations` sees forbidden (and no admin data request succeeds); admin sees all;
  unknown route 404; unknown entity id 404; session expiry redirect; query-param filter survives
  reload.
