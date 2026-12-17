# FE-0001 — React + TypeScript + Vite single-page application

- **Date:** 2026-12-17
- **Status:** Accepted
- **Scope:** frontend runtime, build tool, rendering model

## Context

FinFlow AI needs an operator web console for payments and reconciliation operations. The backend
already exposes a REST API behind an API gateway with JWT auth, refresh/logout, rate limiting,
CORS (default `http://localhost:5173`) and `/api/v1` routing. The console is used by signed-in
operations staff, not indexed by search engines, and must be deployable as a static artifact for a
portfolio project on Compose and Kubernetes.

## Decision

Build one React 19 + TypeScript (strict) SPA with Vite 7. It runs in the browser, calls only the
gateway at `VITE_API_BASE_URL`, uses React Router 7 for client routing, and is built to static
files served by Nginx. No server-side rendering and no browser-facing backend-for-frontend (BFF).

## Alternatives considered

- **Next.js (SSR/RSC):** unnecessary because there is no SEO/public content; adds a Node server,
  deployment surface and another place where tokens/API calls could live. The gateway already owns
  edge concerns.
- **Angular:** viable enterprise framework, but heavier for a small ops console and adds RxJS
  style overhead; React has a better fit with the selected headless table/query/UI libraries.
- **Vue:** also viable; React chosen for larger ecosystem of the chosen primitives (Radix,
  TanStack, Recharts) and familiarity for the portfolio audience.
- **BFF/GraphQL layer:** would duplicate the gateway's routing/auth/CORS and add a second token
  layer; not justified by current API needs.

## Consequences

- Positive: simple static deployment, fast dev feedback (Vite, default port 5173 matching gateway
  CORS default), shared typed contracts, small operational footprint.
- Negative: client must handle loading/error/empty states explicitly; route guards are UX only and
  backend enforces security; Vite env values are public in the bundle; server must serve
  `index.html` for deep links in production.
- Follow-ups: exact dependency versions pinned at M3 after checking peer compatibility; update
  this ADR if SSR/BFF ever becomes necessary.
