# FinFlow AI Frontend

Operator web console for FinFlow AI. **Status (2026-12-17):** M3–M6 implemented locally and
uncommitted; M8 container, Compose, Kubernetes manifests and CI workflow added. All checks below
were measured on 2026-12-17. Axe scans, manual accessibility checks, responsive-width checks, the
full E2E journey suite, `@live` E2E, full-stack Compose and a Kubernetes cluster run are still open.
See [docs/PROJECT_ROADMAP.md](docs/PROJECT_ROADMAP.md) for details.

The frontend is a single-page application (SPA) that talks only to the backend API gateway at
`/api/v1`. It does not read service databases and it never calculates financial truth. Java code in
the backend owns transaction status, amounts and reconciliation results. The UI explains, shows
and performs the actions the backend API allows.

## Features

- Sign in with gateway accounts (access token in memory, refresh token in `sessionStorage`,
  single-flight refresh, logout that clears local state even on 503).
- Role-aware navigation: operator pages and admin-only admin operations/knowledge upload.
- Dashboard from real backend facts: exception insights, recent activity, quick actions and a
  question strip; charts use only backend aggregates with text/table alternatives.
- Transactions: create (idempotency key, 201/200 handling), search with URL filters/pagination,
  detail with kafka event history, cancel and refund.
- Payments: lookup by id, detail with attempts and retry (503/409 guidance).
- Reconciliation: settlement CSV upload, batch results, exception queue, exception detail with
  assign/resolve/ignore/reopen, and insights with window selector.
- AI: exception investigation (verified facts separated from model text, degraded/cached badges,
  sources), preset/free questions, knowledge search, admin knowledge upload (PDF/text, roles).
- Notifications: list with status filter/pagination and read-only detail.
- Admin operations: outbox requeue, per-consumer DLT replay, projection rebuild with confirm
  dialogs and result panels.
- Light/dark theme, keyboard-friendly shell, English copy, plain-text rendering of AI/JSON content.

## Backend interface

| Item                          | Value                                                           |
| ----------------------------- | --------------------------------------------------------------- |
| API base URL (local)          | `http://localhost:8080`                                         |
| Frontend dev origin (default) | `http://localhost:5173` (Vite)                                  |
| Gateway CORS default          | `CORS_ALLOWED_ORIGINS=http://localhost:5173`                    |
| Auth                          | Bearer access token (RS256); access TTL 15 min, refresh TTL 8 h |
| API reference                 | [`../docs/api/README.md`](../docs/api/README.md)                |
| Backend rules                 | [`../AGENTS.md`](../AGENTS.md)                                  |

The gateway CORS default allows `GET`, `POST`, `PATCH` and `OPTIONS`, the headers `Authorization`,
`Content-Type`, `Idempotency-Key` and `X-Correlation-Id`, and exposes `Retry-After` and
`X-Correlation-Id`. Cookies are not allowed.

## Local setup

Requires Node 22.12+ (Node 22 LTS for CI/Docker) and npm 10+.

```bash
cd frontend
npm ci
cp .env.example .env.local        # set VITE_API_BASE_URL=http://localhost:8080
npm run dev                       # http://127.0.0.1:5173
```

`.env.local` is git-ignored. `VITE_API_BASE_URL` is public and baked into the bundle; never put
secrets in `VITE_*` values. The backend gateway needs at least one operator account
(`AUTH_OPERATOR_*`) and, for admin pages, one admin account (`AUTH_ADMIN_*`); see the root README.

## Checks

Measured 2026-12-17:

```bash
npm run typecheck         # passed
npm run lint              # passed
npm run format:check      # passed
npm test -- --run         # 27 files, 164 tests passed
npm run test:coverage     # thresholds pass; lines 90.49%, statements 89.66%, branches 80.28%, functions 90.4%
npm run build             # passed; lazy route chunks; index chunk 701.57 kB (gzip 224.96 kB), shared components chunk 455.94 kB (gzip 130.45 kB)
npm run test:e2e          # 34 mocked Playwright tests passed on desktop and Pixel 7 (journeys, axe scans, responsive checks; requires `npx playwright install chromium`)
```

Tests use Vitest + jsdom + React Testing Library with a stateful MSW mock API
(`src/test/mocks/handlers/index.ts`). Playwright tests use a stateful browser-level API mock
(`e2e/fixtures/mock-api.ts`) and cover feature journeys (`e2e/journeys/`), axe WCAG A/AA scans
(`e2e/quality/axe.spec.ts`), responsive checks at 375/768/1024/1280 px
(`e2e/quality/responsive.spec.ts`), a Pixel 7 mobile journey and shell/auth smoke. `@live` tests
are not written or run. Manual keyboard/screen-reader checks, zoom/reflow and Firefox/WebKit are
still open; see the roadmap M7 results for the measured counts and fixes.

## Container and deployment

```bash
# Build and run the image locally on 127.0.0.1:5173
docker build --build-arg VITE_API_BASE_URL=http://localhost:8080 -t finflow/frontend:0.1.0-SNAPSHOT frontend
docker run --rm -p 127.0.0.1:5173:8080 finflow/frontend:0.1.0-SNAPSHOT

# Compose (with backend services under the app profile)
docker compose --profile app up -d --build
```

Verified locally: image builds; container runs as `uid=101(nginx)`; `/healthz` returns 200;
deep links return `index.html`; hashed assets are cached as immutable; CSP, nosniff,
Referrer-Policy, Permissions-Policy and X-Frame-Options headers are present. `docker compose
--profile app config -q` passes. Not verified: full Compose stack login/API flow, Kubernetes
cluster deployment (`infrastructure/kubernetes/frontend.yaml`), ingress TLS, and the GitHub
Actions workflow (`.github/workflows/frontend.yml`). See [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

## Known limitations and backend gaps

- No batch list, payment list or investigation/audit list API exists. The UI uses lookup forms and
  browser-only recent ids/batches instead of inventing lists.
- Live contract checks (G6 money amount format, G17 rebuild status spelling) were not run against
  a running backend; tests validate against MSW fixtures built from backend source.
- Accessibility and responsive checks beyond automated component tests were not completed.

## Documentation

| Document                                                    | Purpose                                                                 |
| ----------------------------------------------------------- | ----------------------------------------------------------------------- |
| [BACKEND_ANALYSIS.md](docs/BACKEND_ANALYSIS.md)             | Backend capabilities, endpoint inventory, DTOs, rules and gaps          |
| [FRONTEND_ARCHITECTURE.md](docs/FRONTEND_ARCHITECTURE.md)   | Architecture, layers, data flow and module boundaries                   |
| [TECH_STACK.md](docs/TECH_STACK.md)                         | Selected technologies, versions, alternatives and trade-offs            |
| [FOLDER_STRUCTURE.md](docs/FOLDER_STRUCTURE.md)             | Folder tree and directory responsibilities                              |
| [UI_UX_DESIGN.md](docs/UI_UX_DESIGN.md)                     | Layout, pages, design tokens, components, states and accessibility      |
| [API_INTEGRATION.md](docs/API_INTEGRATION.md)               | Backend endpoint contracts and how the UI uses them                     |
| [ROUTING_AND_NAVIGATION.md](docs/ROUTING_AND_NAVIGATION.md) | Routes, layouts, breadcrumbs and role guards                            |
| [STATE_MANAGEMENT.md](docs/STATE_MANAGEMENT.md)             | Server-state, client-state, caching, polling and refresh strategy       |
| [SECURITY.md](docs/SECURITY.md)                             | Token handling, XSS/CSRF posture, CSP, role checks and privacy rules    |
| [TESTING_STRATEGY.md](docs/TESTING_STRATEGY.md)             | Test levels, tools, coverage targets, fixtures and acceptance checks    |
| [DEVELOPMENT_GUIDELINES.md](docs/DEVELOPMENT_GUIDELINES.md) | Coding standards, naming, forms, API hooks, accessibility and review    |
| [DEPLOYMENT.md](docs/DEPLOYMENT.md)                         | Build, environment variables, Docker, Nginx, Compose, Kubernetes and CI |
| [PROJECT_ROADMAP.md](docs/PROJECT_ROADMAP.md)               | Milestones M0–M8, acceptance criteria, task status and measured results |
| [DECISIONS/README.md](docs/DECISIONS/README.md)             | Frontend architecture decision records (FE-0001 to FE-0008)             |

## Scope rules from the project

- Show only data returned by the backend. No invented metrics, percentages or trends.
- Do not log or display secrets, tokens, passwords or full PII in logs, URLs or telemetry.
- The UI must not claim a transaction or reconciliation result it did not receive from the API.
- AI answers are advisory: show them separately from verified backend facts and always show the
  `degraded` state and sources.
