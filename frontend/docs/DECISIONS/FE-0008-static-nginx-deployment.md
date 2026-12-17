# FE-0008 — Static Nginx container deployment

- **Date:** 2026-12-17
- **Status:** Accepted
- **Scope:** build artifact, container, Compose/Kubernetes integration, CI delivery

## Context

The frontend is a static Vite SPA. Local development uses Vite on `http://127.0.0.1:5173`, which
matches the gateway's default CORS origin. The project already delivers backend services as Docker
images and runs Compose and Kubernetes (minikube) with an Ingress. The frontend must deploy as a
container with SPA deep-link support, health checks, caching and security headers, while keeping the
runtime surface small and avoiding a Node server in production.

## Decision

1. Build with Node 22 LTS (`npm ci`, `npm run build`) producing static `dist/`.
2. Runtime image: multi-stage `Dockerfile` using `nginxinc/nginx-unprivileged` (non-root, port
   8080) serving `dist/` with:
   - SPA fallback `try_files $uri $uri/ /index.html`,
   - `/healthz` returning 200 for container/Ingress probes,
   - immutable long cache for hashed assets and no-cache for `index.html`,
   - gzip and security headers: CSP (with `connect-src` for the API origin), nosniff, frame deny,
     referrer policy, permissions policy; HSTS at TLS edge/Ingress.
3. Configuration: `VITE_API_BASE_URL` is a build-time arg/env. One image per environment (no
   runtime config server initially); document this limitation. Never put secrets in `VITE_*`.
4. Gateway CORS: set `CORS_ALLOWED_ORIGINS` to the exact deployed frontend origin(s); never `*`.
5. Compose: add `frontend` service mapping host `127.0.0.1:5173` to container `8080`, built with
   `VITE_API_BASE_URL=http://localhost:8080`, alongside `api-gateway`.
6. Kubernetes: Deployment (2 replicas, probes, resources, non-root), Service, Ingress host/TLS;
   verify on local minikube if available; do not claim verification until run.
7. CI: `.github/workflows/frontend.yml` with install/typecheck/lint/tests/build; optional
   Playwright/Docker steps added when stable. Do not push images from this planning phase.
8. No reverse proxy of `/api` from Nginx by default; browser calls gateway directly per CORS
   design. If same-origin routing is chosen later, document Ingress path handling and update API
   base URL/CORS in an ADR.

## Alternatives considered

- **Node server serving the SPA (Express/Next):** unnecessary runtime and attack surface; backend
  is the API server.
- **Static hosting/CDN only:** fine conceptually but local Compose/minikube integration expected
  for this portfolio; Nginx container is portable.
- **Runtime config injection file:** avoids one build per environment, but adds bootstrap script/
  CSP complexity; not needed for local/portfolio environments. Revisit if multi-environment
  deployments grow.
- **Reverse proxy `/api` through frontend Nginx:** hides CORS but couples containers, duplicates
  gateway routing/TLS concerns and needs extra config; direct gateway calls are simpler.

## Consequences

- Positive: small non-root static container, fast delivery, standard SPA deep-link support,
  security headers centrally set, health endpoint for probes, cache-friendly assets.
- Negative: image is environment-specific due to build-time API URL; no server-side route
  protection (backend enforces security); CSP must be verified against Vite/Radix output and
  adjusted with documented reasoning; deployment docs must record only actually verified checks.
