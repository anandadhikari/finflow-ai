# Frontend Technology Stack (M1)

Date: 2026-12-17. This document records the selected stack, why each part is needed, alternatives,
disadvantages and the final choice. Exact patch versions will be pinned in `package-lock.json` at
M3 with `npm view`; majors below are the compatible target majors as of this date.

## 1. Summary

| Area | Selection | Target major |
|---|---|---|
| Language | TypeScript (strict) | 5.x |
| UI runtime | React | 19 |
| Build tool / dev server | Vite | 7 (or current stable compatible with Node 22 LTS) |
| Routing | React Router (data router, library mode) | 7 |
| Server state | TanStack Query | 5 |
| Client state | Zustand | 5 |
| HTTP client | Axios | 1.x |
| Forms | React Hook Form + Zod (`@hookform/resolvers`) | RHF 7, Zod 4 or 3 if resolver requires |
| Styling | Tailwind CSS | 4 |
| Component primitives | shadcn/ui pattern on Radix UI primitives + Lucide icons | current stable at M3 |
| Tables | TanStack Table (headless) | 8 |
| Charts | Recharts | 3 (or 2.x if React 19 compatibility is better at M3) |
| Notifications | sonner toasts + inline alerts | 2.x |
| Testing | Vitest, React Testing Library, user-event, MSW; Playwright + axe-core | current stable at M3 |
| Lint / format | ESLint 9 flat config, typescript-eslint, Prettier | ESLint 9, Prettier 3 |
| Runtime | Node.js 22 LTS (local machine has Node 26, allowed for dev; CI pins 22 LTS) | 22 LTS |
| Packaging | npm | 10+ |
| Delivery | Static Nginx container | `nginxinc/nginx-unprivileged` or nginx stable |

No state framework, UI kit, date library, GraphQL layer, WebSocket library or micro-frontend
framework is added.

## 2. Major decisions, alternatives and trade-offs

### 2.1 Framework: React + TypeScript + Vite

- **Required for:** interactive ops console with many tables, filters, forms, dialogs and charts;
  shared types for API contracts; fast local feedback.
- **Why React:** largest ecosystem for accessible primitives (Radix), headless tables (TanStack),
  query caching (TanStack Query) and charts (Recharts); strong hiring value for a portfolio; the
  team can follow one component model. TypeScript catches API contract mistakes (field names,
  enums, optional fields) before runtime.
- **Why Vite:** simple SPA dev server with fast HMR, native TypeScript, environment variables
  (`VITE_*`), static production build, no server runtime to deploy. Default dev port `5173` matches
  the gateway CORS default.
- **Alternatives:** Next.js (SSR/RSC not needed; adds a Node server layer, auth complexity and
  deployment surface; this is an authenticated internal console with bearer tokens, not a public
  SEO site); Angular (strong enterprise option, but heavier learning and RxJS overhead for a
  portfolio SPA); Vue (good, but smaller ecosystem fit for the chosen TanStack/Radix stack).
- **Disadvantages:** SPA needs explicit loading/error/empty states and client-side guards are not a
  security boundary; Vite env values are public in the bundle; SPA routing needs server fallback to
  `index.html`.
- **Final choice:** React 19 + TypeScript + Vite 7, React Router 7.

### 2.2 Routing: React Router 7

- **Required for:** URL-addressable pages, deep links for exception/batch/transaction ids, role
  guards, nested layouts, lazy loading.
- **Why:** supports `createBrowserRouter`, loaders optional, nested routes, error boundaries,
  redirects and is the established React router. Its library mode fits a static SPA without a
  framework server.
- **Alternatives:** TanStack Router (type-safe, but extra ecosystem and codegen learning); Wouter
  (small but fewer features for nested admin layouts and guards).
- **Disadvantages:** route config must be kept in one place; lazy chunks need loading fallbacks.
- **Final choice:** React Router 7 in declarative/data router mode with route-level code splitting.

### 2.3 Server state: TanStack Query 5

- **Required for:** caching API data, request deduplication, retries/background refresh control,
  invalidation after mutations, pagination and polling for asynchronous states.
- **Why:** the backend is the source of truth for financial state. TanStack Query treats server data
  as a cache with keys, stale times and invalidation, avoids global stores for remote data and has
  first-class mutation/query states. It supports dependent queries and controlled retry (important:
  never auto-retry financial writes; only safe reads).
- **Alternatives:** Redux Toolkit + RTK Query (more boilerplate; Redux store overkill for this
  feature set); SWR (lighter but smaller mutation/invalidation surface); manual `useEffect` fetching
  (race conditions, no cache, rejected).
- **Disadvantages:** introduces cache freshness rules; query keys must be consistent; invalidation
  logic needs discipline.
- **Final choice:** TanStack Query 5 for all server state; no server data stored in Zustand.

### 2.4 Client state: Zustand 5

- **Required for:** small global UI state: session identity/roles (plus token access), theme,
  sidebar collapse, recent client-only helpers. Forms stay in React Hook Form; URL filters stay in
  query params.
- **Why:** minimal store with hooks, no provider boilerplate, easy to test. Do not use it for API
  data.
- **Alternatives:** React Context (fine for theme/auth but causes provider nesting and re-render
  friction); Redux Toolkit (too heavy for this amount of client state).
- **Disadvantages:** global store can be misused; enforce rules in `STATE_MANAGEMENT.md`; tokens in
  memory need careful interception (see `SECURITY.md`).
- **Final choice:** Zustand 5 for UI/session-only state, with explicit `sessionStorage` handling for
  the refresh token (not via persist middleware to avoid accidental storage of access tokens).

### 2.5 HTTP client: Axios 1.x

- **Required for:** one typed API layer, bearer injection, refresh-and-retry on `401`, timeouts,
  multipart upload, normalised errors and cancellation.
- **Why:** interceptors make the single-flight refresh queue manageable; consistent error shape
  (AxiosError + response); request timeouts per call (normal API 15 s, AI investigation 30 s);
  `AbortController` support.
- **Alternatives:** native `fetch` (zero dependency, but requires hand-written timeout, JSON
  parsing, error normalization and refresh queue; still reasonable, but Axios reduces bespoke
  plumbing); ky (small wrapper, less familiar).
- **Disadvantages:** adds a dependency; interceptors can hide retries if not careful; blob/multipart
  handling needs explicit headers. Must not retry non-idempotent requests blindly except one safe
  token refresh replay.
- **Final choice:** Axios 1.x wrapped in `src/lib/api/client.ts`; components never import Axios
  directly.

### 2.6 Forms and validation: React Hook Form 7 + Zod

- **Required for:** login, transaction creation, filters, exception actions, uploads, admin forms.
  Client validation should mirror backend Bean Validation limits (`@NotBlank`, `@Size`, patterns,
  decimal rules) and show server `fieldErrors`.
- **Why:** RHF has low re-render cost and clean field state; Zod schemas are typed, reusable in
  tests and produce field-to-message errors that can map to API `fieldErrors`. `@hookform/resolvers`
  connects them.
- **Alternatives:** Formik (older, re-render cost), uncontrolled HTML validation only (insufficient
  for complex limits and error mapping), Yup (fine but Zod inference is stronger).
- **Disadvantages:** validation rules can drift from backend; keep a shared constants file and tests
  for each schema. Zod version must match resolver compatibility at M3 (use Zod 3 or 4 based on the
  resolver peer range; do not mix).
- **Final choice:** React Hook Form + Zod + resolvers; server errors always take precedence when
  they arrive.

### 2.7 Styling and UI: Tailwind CSS 4 + shadcn/ui pattern (Radix) + Lucide

- **Required for:** consistent design tokens, responsive layouts, accessible dialogs/selects/
  dropdowns/tooltips/toasts and fast feature delivery without a heavy kit.
- **Why:** Tailwind with CSS variables makes light/dark themes and token consistency simple;
  shadcn/ui components are copied into the repo on top of Radix primitives (keyboard/focus/screen
  reader behavior handled), so we own styling and avoid a vendor theme lock-in; Lucide provides a
  small consistent icon set. Tailwind 4's CSS-first tokens work well with the design tokens in
  `UI_UX_DESIGN.md`.
- **Alternatives:** MUI (large bundle, strong Material look, theme override friction); Ant Design
  (dense enterprise tables, but rigid visual language and heavier CSS); Chakra UI (good, but
  shadcn/Radix gives more direct control and fewer runtime dependencies).
- **Disadvantages:** shadcn code is our code to maintain; Tailwind class strings need discipline and
  shared component wrappers; Radix primitives require correct labelling; no free complete data grid
  (TanStack Table fills that gap).
- **Final choice:** Tailwind CSS 4 + shadcn/ui (Radix) + Lucide; custom app components in
  `src/components`.

### 2.8 Tables and charts: TanStack Table 8 + Recharts

- **Required for:** paginated/filterable server tables (transactions, exceptions, results,
  notifications) and dashboard/insights charts (severity mix, category change, batch findings).
- **Why TanStack Table:** headless, supports server-side pagination/sorting/filtering hooks,
  accessible markup is ours, no license issues, small. We do not need client-side sorting because
  the backend lists are fixed-order and paginated.
- **Why Recharts:** React-native declarative charts, enough for bar/donut/line ops visuals, SVG
  accessible text, lighter than ECharts, easy to theme with CSS variables.
- **Alternatives:** AG Grid / MUI DataGrid (powerful but heavy/licensing for advanced features);
  ECharts (very capable, canvas-based, more config and bundle); Chart.js (canvas, less React
  idiomatic).
- **Disadvantages:** TanStack Table needs our own toolbar/pagination/empty states; Recharts bundle
  size should be checked with route-level lazy loading; charts need text/table alternatives for
  accessibility. No chart lib if data is empty — show empty state instead.
- **Final choice:** TanStack Table 8 + Recharts, charts lazy-loaded inside dashboard/insights routes.

### 2.9 Toasts and notifications

- **Required for:** success/error feedback after mutations and background refresh failure.
- **Why sonner:** small, accessible toast API, works with Tailwind tokens, supports descriptions and
  actions. Inline field errors remain next to fields; toasts never replace critical state.
- **Alternatives:** Radix Toast directly (more code), react-toastify (theming overhead).
- **Disadvantages:** toast spam if multiple queries fail; use inline error states for page-level
  failures and toast only for user-triggered mutation outcomes.
- **Final choice:** sonner for transient toasts + shared inline `Alert`/`ErrorState`.

### 2.10 Testing and quality tools

- **Testing:** Vitest + jsdom + React Testing Library + user-event + MSW for unit/component/
  integration; Playwright + `@axe-core/playwright` for end-to-end and accessibility smoke;
  `@testing-library/jest-dom` for matchers. Mock Service Worker keeps tests at the HTTP boundary so
  components use real API/hook code against exact backend shapes.
- **Lint/format:** ESLint 9 flat config with `typescript-eslint`, `eslint-plugin-react-hooks`,
  `eslint-plugin-jsx-a11y`; Prettier 3 for formatting; `tsc --noEmit` for strict types.
- **Alternatives:** Jest (slower ESM/TS setup with Vite), Cypress (Playwright has better parallel/
  tracing/axe integration), Biome (fast but less plugin coverage for a11y rules today, re-evaluate
  later).
- **Disadvantages:** MSW handlers must be kept in sync with backend contracts; Playwright E2E needs
  a running backend for live smoke tests; test runtime grows with feature count — split unit and E2E
  gates.
- **Final choice:** Vitest/RTL/MSW + Playwright/axe; ESLint/Prettier/tsc.

### 2.11 Delivery: static Nginx container

- **Required for:** production build, SPA fallback, security headers, Docker Compose and Kubernetes
  deployment, health check.
- **Why:** Vite output is static; Nginx (unprivileged image) serves `dist/`, does `try_files ... /
  index.html`, caches hashed assets, sets security headers (CSP, nosniff, referrer policy) and a
  `/healthz` endpoint. Build-time API base URL is injected with `VITE_API_BASE_URL`.
- **Alternatives:** serving from gateway/Ingress directly (more backend coupling), Node SSR server
  (unneeded), CDN only (not local-portfolio friendly).
- **Disadvantages:** environment values are fixed at build time (one image per environment unless
  runtime config injection is added later); Nginx headers need TLS/HSTS at Ingress; no server-side
  route protection (client guard + backend enforcement only).
- **Final choice:** multi-stage Node 22 build -> Nginx unprivileged runtime image.

## 3. Dependency list (planned)

Direct dependencies: `react`, `react-dom`, `react-router`, `@tanstack/react-query`,
`@tanstack/react-table`, `zustand`, `axios`, `react-hook-form`, `zod`, `@hookform/resolvers`,
`sonner`, `lucide-react`, `recharts`, `clsx`, `tailwind-merge`, `class-variance-authority`, Radix
primitives used by shadcn components (`@radix-ui/react-dialog`, `@radix-ui/react-dropdown-menu`,
`@radix-ui/react-select`, `@radix-ui/react-tabs`, `@radix-ui/react-tooltip`, `@radix-ui/react-label`,
`@radix-ui/react-slot`, toast dependency if used), Tailwind CSS + `@tailwindcss/vite`.

Dev dependencies: `typescript`, `vite`, `@vitejs/plugin-react`, `vitest`, `jsdom`,
`@testing-library/react`, `@testing-library/jest-dom`, `@testing-library/user-event`, `msw`,
`@playwright/test`, `@axe-core/playwright`, `eslint`, `@eslint/js`, `typescript-eslint`,
`eslint-plugin-react-hooks`, `eslint-plugin-jsx-a11y`, `prettier`, `tailwindcss`,
`@tailwindcss/vite`.

No chart/testing/storybook dependencies are pulled into the production bundle except runtime UI
libraries. No external font CDN; if Inter is self-hosted, add `@fontsource-variable/inter` and
`@fontsource-variable/jetbrains-mono` or bundled woff2 assets.

## 4. Version and compatibility rules

- Pin exact versions at M3 with the current stable releases verified via `npm view`; commit
  `package-lock.json` and use `npm ci` in CI and Docker.
- React 19 + Recharts: if Recharts 3 does not support React 19 cleanly at installation time, use
  Recharts 2.x latest or re-evaluate the chart library; do not force `--legacy-peer-deps` without a
  recorded ADR update.
- Zod: use the version supported by the installed `@hookform/resolvers` peer range.
- Node: CI and Docker pin Node 22 LTS. Local Node 26 is acceptable for development; do not rely on
  Node 26-only APIs.
- Renovate/Dependabot updates are reviewed with `npm audit` and tests; no blind major upgrades.

## 5. Rejected choices summary

| Option | Why not chosen |
|---|---|
| Next.js SSR | No SEO/public content; adds server runtime and token handling complexity; backend is the API server |
| Angular | Heavier framework for this small ops console; React stack has better fit with chosen headless libraries |
| Redux Toolkit | Overkill; TanStack Query owns server state, Zustand owns small UI state |
| MUI / Ant Design | Heavy bundle and theme lock-in; shadcn/Radix gives accessible primitives we control |
| GraphQL / BFF | Backend already has a gateway with CORS, auth and aggregation per service; no need for a second backend |
| Chart.js / ECharts | Recharts is enough for the small number of ops charts and is React-native |
| Jest | Vitest shares Vite config and is faster for this stack |
| Storybook (initial) | Not required for MVP; can be added in M7 if component catalogue grows |
