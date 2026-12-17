# Frontend Architecture Decision Records

Date: 2026-12-17. Each ADR records one decision with context, alternatives considered and
consequences. Backend ADRs live in the repository root `docs/decisions/`; these cover the frontend
only. Status values: Accepted, Superseded, Deprecated. Update an ADR or add a new one when a
decision changes; do not rewrite history silently.

| ADR | Title | Status | Decision summary |
|---|---|---|---|
| [FE-0001](FE-0001-react-typescript-vite-spa.md) | React + TypeScript + Vite single-page application | Accepted | Static SPA talking to the API gateway; no SSR/BFF |
| [FE-0002](FE-0002-feature-based-structure-and-state-split.md) | Feature-based structure and server/client state split | Accepted | Features own their API/hooks/components; TanStack Query for server state, Zustand for small UI/session state, URL for filters |
| [FE-0003](FE-0003-tailwind-radix-shadcn-ui.md) | Tailwind CSS 4 + Radix/shadcn UI system | Accepted | Tokenized Tailwind with in-repo accessible primitives on Radix |
| [FE-0004](FE-0004-authentication-and-token-session.md) | Authentication and token session handling | Accepted | Access token in memory, refresh token in sessionStorage, single-flight refresh, role guards with backend enforcement |
| [FE-0005](FE-0005-api-client-and-error-contract.md) | API client and shared error contract | Accepted | One Axios wrapper, normalized ApiError, exact shared error body handling, no auto retry of writes |
| [FE-0006](FE-0006-tables-and-charts.md) | TanStack Table and Recharts | Accepted | Headless server-paginated tables and a small set of accessible ops charts |
| [FE-0007](FE-0007-testing-stack.md) | Testing stack and quality gates | Accepted | Vitest/RTL/MSW, Playwright/axe, strict TypeScript/ESLint/Prettier |
| [FE-0008](FE-0008-static-nginx-deployment.md) | Static Nginx container deployment | Accepted | Node build -> unprivileged Nginx, SPA fallback, security headers, build-time API URL |

Cross-cutting documents: [../TECH_STACK.md](../TECH_STACK.md),
[../FRONTEND_ARCHITECTURE.md](../FRONTEND_ARCHITECTURE.md), [../SECURITY.md](../SECURITY.md),
[../DEPLOYMENT.md](../DEPLOYMENT.md).
