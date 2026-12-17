# State Management

Date: 2026-12-17. Status: planned for M4+. Two separate layers:

1. **Server state** (remote API data): TanStack Query 5. Never copied into Zustand or Redux.
2. **Client state** (session, UI preferences, filters, forms): Zustand for tiny global state; URL
   for shareable filters/pagination; React Hook Form for forms; local component state for dialogs
   and transient UI.

## 1. Query client defaults

```ts
new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,           // lists and details default 30 s
      gcTime: 5 * 60_000,          // keep unused cache 5 min
      retry: 1,                    // only safe GET queries; retry on network/5xx, not 4xx
      refetchOnWindowFocus: false, // ops console: avoid surprise refreshes; manual/polling instead
      refetchOnReconnect: true,
    },
    mutations: {
      retry: 0,                    // never auto-retry writes (financial/admin actions)
    },
  },
});
```

Override per query:
- `insights`: staleTime 30 s, refetch on mount; window changes use a new key (`days`).
- transaction detail: `refetchInterval` 3000 ms when status is `CREATED` or `PROCESSING`, else
  `false`; events query same when non-terminal or when any event has `publishedAt === null`;
  disable polling when `document.hidden` (TanStack Query default pauses in background).
- lists: staleTime 15 s; keep previous data on page/filter change if UI benefits; no polling.
- AI investigation mutation: no retry, 30 s timeout; stored result can be cached by `investigationId`
  for the session; no auto refetch of a POST investigation.
- knowledge search: mutation-style query triggered by submit; `staleTime: 0`; no keep-alive needed.
- notifications list: staleTime 30 s; detail 60 s (immutable after terminal delivery).
- exception detail: staleTime 15 s; refetch after any action.

Retry classification in query client: retry GET network errors and 5xx once with short delay; never
retry `400/401/403/404/409/429`; token refresh is handled by Axios interceptor, not Query retry.

## 2. Query key conventions

Keys are feature-owned factories, exported from feature hooks so invalidation stays consistent:

| Feature | Keys |
|---|---|
| transactions | `['transactions','list',filters]`, `['transactions','detail',id]`, `['transactions','events',id]` |
| payments | `['payments','detail',id]` |
| reconciliation | `['reconciliation','batches',id,{matchStatus,page,size}]`, `['reconciliation','exceptions','list',filters]`, `['reconciliation','exceptions','detail',id]`, `['reconciliation','exceptions','insights',days]` |
| notifications | `['notifications','list',filters]`, `['notifications','detail',id]` |
| ai | `['ai','knowledge','search',query]`, `['ai','questions',{question,days}]` (mutation-style optional), `['ai','investigation',id]` |
| dashboard | composes public keys from above; optional `['dashboard','...']` only if aggregating without new backend calls |

Filters/key objects must be stable primitives (serialize query params deterministically) to avoid
cache duplicates. Do not put tokens or sensitive values in keys.

## 3. Mutations and invalidation

| Mutation | On success | Cache updates / invalidation |
|---|---|---|
| login / refresh | set session, navigate | clear stale cache on user switch; no protected queries before login |
| logout | clear session | `queryClient.clear()`, remove refresh token |
| create transaction | toast (`201` new / `200` replay), navigate detail | set/populate `['transactions','detail',id]` with response; invalidate `['transactions','list']` |
| cancel / refund transaction | toast; update detail from response | set detail response; invalidate transaction list and events |
| retry payment | toast; update payment detail from response | set `['payments','detail',id]` with returned payment (or invalidate detail query); no list exists |
| upload settlement | result panel with batch; store recent batch id | set/replace batch query if cached; no batch list query |
| run reconciliation | result panel from summary; update batch screen | invalidate batch results query; invalidate exception lists and insights (new exceptions may exist) |
| resolve / ignore / assign / reopen exception | toast; set detail with returned exception | invalidate exception lists and insights; update detail cache with response |
| AI investigation | render answer; cache by id | no list invalidation; invalidate nothing else (facts unchanged) |
| AI question | render answer + insights | optionally set insights cache for chosen days from response.insights |
| knowledge upload | result panel; suggest search | invalidate all `['ai','knowledge','search']` queries |
| admin outbox requeue | result panel counts | no list endpoint; optionally invalidate relevant details? Do not refetch unrelated financial state automatically; show result counts |
| admin DLT replay | result panel counts | same; user may refresh affected screens manually |
| admin projection rebuild | result panel | optional invalidate exceptions/insights? Projection rebuild does not change exception rows; no auto refetch needed |

Mutation error handling: normalize via Axios interceptor; map `fieldErrors` to form fields in the
component; show general alert/toast; on `409` call `queryClient.invalidateQueries` for the affected
detail/list and show conflict message; on `401` interceptor handles refresh; never retry mutation.
Optimistic updates: **not used for financial state or admin actions.** Only safe local UI
conveniences (e.g. dialog opening, theme) update immediately. If a later UX requires optimistic
exception assignment, it needs an ADR and rollback/refetch logic on `409`.

## 4. URL state

Shareable/filter state lives in URL query params, parsed and validated by Zod schemas:
- transactions: `status`, `customerId`, `createdFrom`, `createdTo`, `page`, `size`.
- exceptions: `status`, `severity`, `category`, `batchId`, `page`, `size`.
- batch results: `matchStatus`, `page`, `size`.
- notifications: `status`, `page`, `size`.
- insights/dashboard: `days`.
Defaults are omitted from the URL (e.g. page 0, size 20, days 7); invalid values fall back to
defaults and show a small hint. Changing a filter resets `page` to 0. Use `useSearchParams` helpers;
do not store tokens/passwords or free-text sensitive data in URLs.

## 5. Client stores

### 5.1 Auth store (`stores/auth-store.ts`)

State (memory only):
```ts
interface AuthSession {
  username: string;
  roles: string[];           // from TokenResponse.roles / token claims for display
  accessToken: string;       // memory only
  expiresAt: number | null;  // epoch ms derived from expiresIn / exp for display hints
  status: 'bootstrapping' | 'authenticated' | 'anonymous';
}
```
Actions: `setSession(tokenResponse, username)`, `clearSession()`, `setStatus()`.
Refresh token lives in `lib/auth/tokens.ts` using `sessionStorage` key `finflow.auth.refresh_token`
(see [SECURITY.md](SECURITY.md) for rationale and risks). Do **not** use Zustand `persist`
middleware for tokens; only theme/sidebar prefs are persisted. Selectors read roles/access token;
Axios interceptor reads the current token through a getter (not a stale closure).

### 5.2 UI store (`stores/ui-store.ts`)

`theme: 'light' | 'dark' | 'system'`, `sidebarCollapsed: boolean`. Persist to localStorage keys
`finflow:ui:theme` and `finflow:ui:sidebar` only. Apply theme class in provider effect; listen to
`prefers-color-scheme` when system. No server data.

### 5.3 Local storage conveniences

- `finflow:recent-batches`: array (max ~10) of `{id, batchReference, source, businessDate, createdAt}`
  from settlements uploaded/opened in this browser. Clearly labelled browser-only, removable, never
  treated as source of truth (backend has no batch list endpoint).
- `finflow:recent-payment-ids`: optional recent payment ids (max ~10) for the lookup page; same
  rules.
- Do not store transaction/customer/AI data or tokens in localStorage. Data minimisation: clear
  these keys on explicit user action (clear button) and do not include in support bundles/logs.

## 6. Form state

- React Hook Form owns field values, dirty/touched, submit state; Zod resolver validates on submit
  and optionally on blur. Validation messages mirror backend constraints from
  `API_INTEGRATION.md`/`UI_UX_DESIGN.md` and shared limits constants.
- Server `fieldErrors` are merged into RHF via `setError(field, { message })`; unknown fields go to
  a form-level alert; focus moves to first invalid field.
- Idempotency key for transaction create: generated on form mount (`crypto.randomUUID()`), kept in
  form state / ref across retries of the same intent, regenerated after success or explicit reset.
- Unsaved changes: show a confirmation when leaving the create form with dirty fields if navigation
  would discard input (optional in M5; use beforeunload/dialog for create transaction and uploads
  with selected file; do not trap users in filter forms).
- Character counters for bounded text fields (notes, reasons, questions, assignedTo) and
  server-mirroring patterns for uppercase fields (auto-uppercase on input is convenient but validate
  and send uppercase; do not silently change uppercase-only values otherwise).

## 7. Loading, error and stale data behavior

- Initial load: skeleton; error replaces content with `ErrorState` + Retry; empty shows
  `EmptyState`.
- Background refresh: keep existing data, show a subtle "Updating…" text/spinner and last-updated
  timestamp on polling/refetch; do not blank tables.
- Polling transaction detail/events: stop when status is terminal (`SUCCESS`, `FAILED`, `CANCELLED`)
  and all events are published; show "Updating automatically" hint with manual refresh; pause in
  hidden tab.
- Global API outage: each query shows its own error state; avoid duplicate toasts for every failed
  query; page-level banner can indicate connectivity issue with Retry.
- Stale AI/insights: show `generatedAt` or `createdAt` from backend where available; never pretend
  an answer is fresh beyond what backend says. Cached investigation shows `cached` badge; question
  result shows `generatedBy` and insights `generatedAt`.
- Logout/login of a different user: `queryClient.clear()` prevents showing previous user's cached
  data.

## 8. Testing state

Unit-test: query key factories, filter URL parsers, token store helpers, refresh single-flight
logic (with mocked Axios), invalidation behavior with QueryClient test wrapper, form schema
validation. Component tests use MSW to verify loading/empty/error/success transitions and that
mutations invalidate/refetch expected queries. No test asserts private store shape unless needed;
assert user-visible behavior.
