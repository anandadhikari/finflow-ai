# Frontend Architecture

Date: 2026-12-17. Status: design complete; M3–M6 implemented locally (uncommitted) and M8 container/Compose/K8s/CI artifacts added. Companion documents:
[TECH_STACK.md](TECH_STACK.md), [FOLDER_STRUCTURE.md](FOLDER_STRUCTURE.md),
[API_INTEGRATION.md](API_INTEGRATION.md), [STATE_MANAGEMENT.md](STATE_MANAGEMENT.md),
[SECURITY.md](SECURITY.md), [ROUTING_AND_NAVIGATION.md](ROUTING_AND_NAVIGATION.md).

## 1. Architecture at a glance

```
Browser (React SPA, static build served by Nginx)
   │  HTTPS + Bearer JWT
   ▼
API Gateway :8080  (CORS, auth, token refresh/logout, Redis rate limit, X-Correlation-Id)
   ├── /api/v1/auth/*             → gateway itself
   ├── /api/v1/transactions/*     → transaction-service
   ├── /api/v1/payments/*         → payment-service
   ├── /api/v1/settlements/*      → reconciliation-service
   ├── /api/v1/reconciliation/*   → reconciliation-service
   ├── /api/v1/notifications/*    → notification-service
   ├── /api/v1/ai/*               → ai-assistant-service
   └── /api/v1/admin/*            → owning service (specific routes before generic)
```

The frontend is a **single deployable SPA** with no server-side rendering and no backend-for-frontend.
The gateway already provides the cross-cutting edge concerns (JWT, revocation, rate limit, CORS,
routing, correlation id). A BFF would duplicate those concerns, add deployment work and need a
second token-handling layer for no current benefit.

## 2. Principles

1. **Backend is the source of truth.** Financial state, statuses, amounts, exceptions and AI facts
   come only from API responses. The UI formats and displays them; it never derives or mutates
   financial truth locally.
2. **Thin pages, feature modules.** Route pages compose layout and feature components; domain
   logic lives in `features/<name>/` (API calls, query hooks, schemas, components).
3. **Explicit states.** Every data view has loading, empty, error, stale/refreshing and success
   states. AI results have `degraded` and `cached` states.
4. **Server state and client state are separate.** TanStack Query owns remote data; Zustand owns
   session/UI preferences; forms own form state; URL owns shareable filters/pagination.
5. **Role-aware shell, enforced by backend.** Navigation and actions are hidden/shown by role, but
   every request is still subject to backend `401`/`403`.
6. **No secret or PII leaks.** Tokens never go to logs, URLs or error reports; no analytics or
   third-party scripts.
7. **Accessible by default.** Semantic HTML, labelled inputs, keyboard operability, visible focus,
   accessible names and status text not carried by colour alone.
8. **Honest UX about backend limits.** Where an API is missing (payments list, batch list,
   investigations list, audit lists), the UI offers safe lookup/creation flows and tells the user
   what is not available. No fake data, no invented dashboard numbers.
9. **Fail visibly, recover safely.** Network/5xx/409 errors are shown with an action; financial
   writes are never silently retried; refresh is single-flight; logout clears local state even if
   the API is unreachable.

## 3. Layers

| Layer | Location (planned) | Responsibility | Must not contain |
|---|---|---|---|
| App shell / bootstrap | `src/app/` | Providers (QueryClient, Router, theme, toaster), error boundary, app mount | Business logic |
| Layouts | `src/layouts/` | App shell, auth layout, error layout | Data fetching |
| Pages | `src/pages/` | Route components; compose feature components and hooks; read route params/search params | Inline API calls, deep state manipulation |
| Features | `src/features/<feature>/` | Feature API functions, query hooks, Zod schemas, presentational components, formatters | Cross-feature imports of internals |
| UI components | `src/components/ui/` | shadcn-style primitives (button, input, dialog, table, tabs, badge, ...) | Feature-specific logic |
| Common components | `src/components/common/` | Generic reusable pieces (DataTable, PaginationBar, EmptyState, ErrorState, StatusBadge, Money, DateTime, JsonViewer, ConfirmDialog, CopyButton, PageHeader) | Feature API calls |
| API core | `src/lib/api/` | Axios instance, base URL, interceptors, refresh lock, error normalization, endpoint helpers | UI state |
| Auth core | `src/lib/auth/` | Token decode (display only), token storage helper, expiry check | Authorization decisions alone |
| Utilities | `src/lib/utils/` | `cn`, formatting, validation helpers, URL/search-param helpers | Side effects / network |
| Stores | `src/stores/` | Auth/session store (memory + refresh token bridge), UI store (theme, sidebar) | Server data cache |
| Types | `src/types/` | Shared API envelope, pagination, common enums | Feature-only DTOs (those stay in feature) |
| Styles | `src/styles/` | Tailwind entry, design tokens, theme variables, base rules | Component-specific hacks |
| Test support | `src/test/` | Vitest setup, MSW server/handlers, fixtures, render helper | Production imports |

Dependency direction: `pages -> features -> components/common -> components/ui` and everything may
use `lib`, `types`, `stores` only where appropriate. `components/ui` imports nothing from
`features`. A feature exposes a small public surface through its `index.ts`; other features import
only that.

## 4. Data flow

### 4.1 Read flow

```
Page (route params/URL filters)
  -> feature hook (useQuery with key + api function)
      -> Axios client (base URL, bearer token from auth store, timeout)
          -> gateway -> service
      -> Axios response interceptor (correlation id capture, error normalization)
  -> Query cache (staleTime, refetch policy)
  -> Presentational components (table, cards, charts, states)
```

### 4.2 Write flow

```
Form (RHF + Zod)
  -> useMutation(apiFn)
      -> on success: toast, invalidate related query keys, navigate/close dialog as appropriate
      -> on error: map fieldErrors to form fields; show general error with correlation id; no silent retry
```

Financial writes (`POST` transactions, cancel, refund, payment retry, settlement upload/run,
exception actions, admin actions) are **never** automatically retried by query/mutation defaults.
Only a single idempotent token refresh replay is automatic. Creating a transaction reuses the same
`Idempotency-Key` if the user retries the same form submission after a network failure; a new key is
generated only after success or form reset.

### 4.3 Auth flow

```
Login form -> POST /api/v1/auth/token
  -> store accessToken + user/roles in memory; store refreshToken in sessionStorage
  -> schedule/derive expiry from expiresIn; route to originally requested page or /dashboard

Any 401 on a non-auth API call
  -> single-flight POST /api/v1/auth/refresh with refreshToken
      -> success: update session (new pair), replay original request once
      -> failure: clear session, redirect /login?reason=session-expired
  -> if replay also 401: clear session, redirect /login

App reload
  -> if sessionStorage refreshToken exists: refresh once before showing protected routes
  -> otherwise show /login
```

Logout calls `POST /api/v1/auth/logout` with the bearer access token and body refresh token, then
always clears the local session in `finally`, even if the call fails (for example `503` when Redis
is down). The UI shows a short warning if the server could not confirm revocation, and tells the
user their local session is closed.

### 4.4 Error flow

Axios interceptor normalizes all failures to an `ApiError`:

```ts
type ApiError = {
  status: number | null;        // null for network/timeout
  code: 'network' | 'timeout' | 'http';
  message: string;              // server message or safe fallback
  fieldErrors: { field: string; message: string }[];
  path?: string;
  timestamp?: string;
  correlationId?: string;       // from response or request header
  retryAfterSeconds?: number;   // from Retry-After on 429
};
```

- `400`: show field errors beside inputs; general message for CSV/batch validation.
- `401`: refresh once; if still failing, session expired flow.
- `403`: show permission message; hide action that is not allowed; never loop.
- `404`: show not-found state with link back to the list.
- `409`: show conflict message; refresh the affected query so the user sees current state.
- `429`: show countdown/`Retry-After`; disable duplicate submit until cooldown ends; no auto-retry.
- `503`: show service-unavailable message; for payment retry/circuit open state, explain that
  nothing was charged; for refresh/logout, explain revocation store unavailable.
- `500`/network/timeout: show friendly message with retry button and correlation id when present.

## 5. Module boundaries

| Module | Owns | Key screens |
|---|---|---|
| `auth` | session, tokens, login page, guards, user menu | `/login`, guards |
| `dashboard` | summary cards and charts from real APIs | `/dashboard` |
| `transactions` | create, list, detail, events, cancel, refund | `/transactions`, `/transactions/new`, `/transactions/:id` |
| `payments` | payment lookup/detail, retry | `/payments`, `/payments/:id` |
| `reconciliation` | settlement upload, batch results, exception list/detail/actions, insights | `/reconciliation/*` |
| `notifications` | notification list/detail | `/notifications`, `/notifications/:id` |
| `ai` | investigation panel, portfolio questions, knowledge search/upload | exception detail panel, `/ai/*` |
| `admin` | outbox requeue, DLT replay, projection rebuild | `/admin/operations` |
| `shared` | components, api client, formatters, hooks | everywhere |

Cross-feature needs (for example exception detail opening an AI investigation) go through the
feature's public component/hook, not its private files: `features/ai` exports
`InvestigationPanel`; `features/reconciliation` renders it. The dashboard imports query hooks from
features' public surfaces (`useExceptionInsights`, `useTransactionList`, `useNotificationList`).

## 6. Routing and rendering strategy

- `createBrowserRouter` with a root error boundary, `AuthLayout` for login, `AppLayout` for the
  authenticated shell, and `RequireAuth` / `RequireRole` guards.
- Every page is lazy-loaded (`React.lazy` / route `lazy`) except the shell and login; charts are
  loaded only on dashboard/insights/batch pages.
- URL query parameters store filters, pagination and selected tabs so views are shareable and the
  back button works. Forms and dialogs are local state.
- Lists use server pagination (`page`, `size<=100`); tables are rendered with TanStack Table and a
  shared pagination bar. No client-side fetching of all pages to mimic totals.

## 7. Performance approach

- Route-level code splitting, chart library split out, `React.memo` only where measured.
- `staleTime` tuned per data type; no polling on static data; polling only on in-flight transaction
  detail/events and explicit refresh.
- Vite production build with hashed assets and long-cache headers; Nginx gzip; no external fonts
  or CDNs.
- Keep dashboard to a small number of bounded queries (`size` limited); no N+1 browser requests.
- Avoid loading large lists unnecessarily; default page size 20, allow 20/50/100.
- Measure real bundle size/build output at M8 and record only measured values.

## 8. Architectural decisions

Recorded as ADRs in [DECISIONS/](DECISIONS/README.md): React/TypeScript/Vite SPA (FE-0001),
feature-based architecture and state split (FE-0002), Tailwind/Radix/shadcn UI (FE-0003), token
session handling (FE-0004), API client and error contract (FE-0005), tables/charts (FE-0006),
testing stack (FE-0007), static Nginx deployment (FE-0008).

## 9. Out of scope for the first frontend release

- Real-time push (WebSocket/SSE) for transaction status. Polling of in-flight items is enough.
- Offline mode / service worker PWA.
- Multi-tenant switching (backend is single-tenant, ADR 0029).
- User administration, password reset or sign-out-everywhere (no backend API).
- Server-side rendering, SEO, public marketing pages.
- Direct calls to backend service ports or actuators.
- Client-side financial calculations presented as truth.
- File preview beyond text snippets of runbook chunks; no client-side PDF rendering requirement.
