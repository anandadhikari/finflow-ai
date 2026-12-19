# Deployment

Date: 2026-12-17. Status: **implemented locally for M8**; the Docker image, container smoke,
Compose config, Kubernetes manifests and CI workflow exist. The container and full-stack Compose
stack were built and checked locally (see section 8); a Kubernetes cluster run and a GitHub Actions
run were not verified. Record measured results only after running the commands.

## 1. Build and environment

- Toolchain: Node 22 LTS, npm (`npm ci`), Vite build output in `frontend/dist/`.
- Environment variables are **build-time** in Vite; any `VITE_*` value is public in the bundle.
  Never put secrets, keys, passwords or private URLs here.

| Variable | Required | Example (dev) | Purpose |
|---|---|---|---|
| `VITE_API_BASE_URL` | yes | `http://localhost:8080` | Gateway base URL; API calls use `<base>/api/v1/...`. In production set the public gateway origin (or same-origin path if reverse-proxied). No trailing slash; validate in env parser. |
| `VITE_APP_VERSION` | optional | `0.1.0` | Shown in footer/admin; default from package version at build time. Do not inject secrets |
| `VITE_SETTLEMENT_MAX_FILE_MB` | optional | `5` | Client hint; must match backend `SETTLEMENT_MAX_FILE_SIZE` |
| `VITE_AI_MAX_FILE_MB` | optional | `2` | Client hint; must match backend `AI_MAX_FILE_SIZE` |

`.env.example` documents these with placeholders; `.env.local` is git-ignored.

Local build/check commands (from M3):

```bash
cd frontend
npm ci
npm run typecheck
npm run lint
npm run test -- --run
npm run build          # outputs dist/
npm run preview        # serve dist/ locally for a check
```

## 2. CORS and origin alignment

The gateway allows `http://localhost:5173` by default. For any deployed frontend origin, set the
gateway environment variable `CORS_ALLOWED_ORIGINS` to the exact frontend origin(s):
- One origin: `CORS_ALLOWED_ORIGINS=https://finflow.example.com`
- Multiple: comma-separated (`https://finflow.example.com,https://finflow-admin.example.com`)
- Never use `*` (the gateway rejects wildcard origins).

The origin must match exactly (scheme, host, port). If the frontend is served on a different host
from the API, the browser sends CORS preflights; the gateway already allows `GET, POST, PATCH,
OPTIONS` and the four headers (`Authorization, Content-Type, Idempotency-Key, X-Correlation-Id`),
and exposes `Retry-After, X-Correlation-Id`. Cookies are not used.

Kubernetes: update the `finflow-config`/gateway Deployment or `finflow-secrets` (non-secret value
can be in ConfigMap) with `CORS_ALLOWED_ORIGINS`; restart/rollout gateway. Current gateway
`ConfigMap` applies to all services via envFrom; adding the variable there is acceptable if all
services ignore it; verify gateway picks it up after rollout.

## 3. Docker image

`frontend/Dockerfile`, multi-stage:

```dockerfile
# syntax=docker/dockerfile:1
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG VITE_API_BASE_URL=http://localhost:8080
ENV VITE_API_BASE_URL=$VITE_API_BASE_URL
RUN npm run build

FROM nginxinc/nginx-unprivileged:stable-alpine AS runtime
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/healthz >/dev/null || exit 1
```

- Build argument `VITE_API_BASE_URL` bakes the API origin into the static bundle; build one image
  per environment (or add runtime config injection later with an ADR; not needed for local/portfolio).
- Runtime runs as non-root (nginx-unprivileged listens on 8080 in container).
- Tag planned: `finflow/frontend:<version>` (matching backend image naming style).
- `.dockerignore`: `node_modules`, `dist`, `coverage`, `playwright-report`, `test-results`, `.env.local`,
  `.git`, docs optional.

## 4. Nginx configuration

`frontend/nginx.conf` is copied to `/etc/nginx/templates/default.conf.template`; the image
entrypoint substitutes only `API_ORIGIN` (default `http://localhost:8080`, override at run time).
Nginx variables such as `$uri` are left unchanged. Requirements:
- Listen 8080; root `/usr/share/nginx/html`.
- SPA fallback: `location / { try_files $uri $uri/ /index.html; }`.
- `location = /healthz { access_log off; add_header Content-Type text/plain; return 200 "ok\n"; }`
- Cache hashed assets under `/assets/` with `Cache-Control: public, max-age=31536000, immutable`;
  `index.html` with `Cache-Control: no-cache, no-store, must-revalidate` (or `no-cache`).
- Security headers (adjust CSP `connect-src` to API origin):
  - `Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; connect-src 'self' <API_ORIGIN>; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'`
    (`data:` is needed because Vite inlines one small JetBrains Mono font file as a data URL.)
  - `X-Content-Type-Options: nosniff`
  - `Referrer-Policy: strict-origin-when-cross-origin`
  - `Permissions-Policy: camera=(), microphone=(), geolocation=(), payment=()`
  - `X-Frame-Options: DENY`
- gzip on for text/css/js/json/svg; client_max_body_size not relevant to frontend (uploads go
  directly to gateway); avoid open proxy; no directory listing.
- Optional `/api` reverse proxy is **not** default: the frontend calls the gateway URL directly per
  CORS design. If same-origin proxy is preferred later, configure gateway CORS/Ingress accordingly
  and update `VITE_API_BASE_URL` to empty/`/` with a documented decision.

## 5. Docker Compose

Add a `frontend` service to root `docker-compose.yml` (M8), for example:

```yaml
frontend:
  build:
    context: ./frontend
    args:
      VITE_API_BASE_URL: ${FRONTEND_API_BASE_URL:-http://localhost:8080}
  image: finflow/frontend:0.1.0-SNAPSHOT
  ports:
    - "127.0.0.1:5173:8080"
  depends_on:
    api-gateway:
      condition: service_started   # api-gateway has no Compose healthcheck
```

- Compose host port 5173 maps to container 8080; origin `http://localhost:5173` matches the
  gateway CORS default, so local Compose works without extra CORS settings.
- The backend `api-gateway` must be on the same Compose network; browser calls
  `http://localhost:8080` (host-mapped gateway) from the page at `http://localhost:5173`; CORs
  permits it.
- Profile: include under `app` profile alongside services so `docker compose --profile app up -d --build`
  starts it (M8 decision; document in root README when implemented). Do not edit root compose until
  M8 task.

## 6. Kubernetes

Manifests under `infrastructure/kubernetes/` (or `frontend/infrastructure/k8s/` if kept separate;
choose one in M8 and document):
- `Deployment frontend`: 2 replicas, image `ghcr.io/<owner>/finflow-ai/frontend:<tag>`, container
  port 8080, readiness/liveness probes `GET /healthz`, resource requests/limits, non-root security
  context, graceful termination.
- `Service frontend`: ClusterIP port 80 -> 8080.
- `Ingress` (extend existing `infrastructure/kubernetes/ingress.yaml` or add a second host):
  - frontend host e.g. `app.finflow.local` -> `/` to frontend Service; TLS via existing
    `finflow-tls` pattern or separate host cert.
  - API host e.g. `api.finflow.local` or path `/api` on the same host -> api-gateway Service; if
    same host different path, update `VITE_API_BASE_URL` accordingly and gateway route paths remain
    `/api/v1` (Ingress path rewrite needed only if prefix chosen; simplest is two hosts or same
    origin host routing `/api` directly to gateway without rewrite).
- Gateway `CORS_ALLOWED_ORIGINS` must include the public frontend origin (`https://app.finflow.local`
  or `http://app.finflow.local` for local port-forward TLS check). Local minikube Docker-driver
  ingress IP is not reachable from Windows host; use port-forward to ingress controller for checks
  (pattern from backend docs).
- Image load on minikube: `minikube image load finflow/frontend:<tag>`; apply manifests; rollout
  status; verify `/healthz` and login through public host using curl; record observed results.
- Update docs/operations/releases.md/deploy.yml plan if frontend is included in release workflow;
  not part of this planning phase.

## 7. CI/CD

New `.github/workflows/frontend.yml` (M8) on PR/push touching `frontend/**`:
1. Setup Node 22 with npm cache.
2. `npm ci`.
3. `npm run typecheck`, `npm run lint`, `npm run test -- --run --coverage`.
4. `npm run build`.
5. Optional Playwright smoke if browser install and mock API server are configured in CI (keep
   pipeline reliable; live backend E2E stays manual/nightly until backend is available to runner).
6. Optional Docker build/push on tags, mirroring backend `docker-publish.yml` naming; do not push
   unless the release decision is made.
Secrets: none needed for PR checks; live E2E credentials come from manual/nightly secrets env,
never committed.

## 8. Deployment verification checklist (M8, run and record)

Measured on 2026-12-17 (Docker 29.10.1, Node 22 alpine build image, nginx-unprivileged stable-alpine):

- [x] `npm ci`, typecheck, lint, format:check, unit tests with coverage and build succeed.
- [x] Built container starts as non-root (`uid=101(nginx)`); `/healthz` returns 200 `ok`; SPA deep-link
      `/transactions/<uuid>` returns 200 `text/html`; hashed assets return
      `Cache-Control: public, max-age=31536000, immutable`; CSP, nosniff, Referrer-Policy,
      Permissions-Policy and X-Frame-Options headers present on responses.
- [x] Login through deployed frontend origin works against real gateway; allowed-origin preflight
      returned 200. (Live Compose run, 2026-12-17 UTC.)
- [ ] Disallowed origin blocked. (Not checked.)
- [x] Role checks against real backend: operator gets the forbidden page for admin routes and the
      knowledge page hides upload; admin sees both. (Direct operator API 403 was not rechecked in
      the browser; backend and mocked tests cover it.)
- [x] Session refresh/logout: live refresh after a full page reload kept the session; sign-out
      returned to login. Expired-token behavior is covered by component tests with MSW.
- [x] Key journeys smoke-tested against local Compose with observed results recorded (17 browser
      steps passed, see roadmap M7/M8).
- [x] CSP console shows no violations. (First live run blocked an inlined data-URL font and was
      fixed with `font-src 'self' data:`; the rerun had 0 console/page errors.)
- [ ] No external requests except API origin. (Not separately audited from the network log.)
- [ ] Rollback: previous image tag deploy (not exercised).

## 9. Known deployment constraints

- One static image per `VITE_API_BASE_URL` environment (build-time injection). To change API URL
  without rebuilding, a runtime config file scheme would be needed (not planned now).
- CORS configuration lives in the backend gateway; frontend deployment order should set
  `CORS_ALLOWED_ORIGINS` before testing from a new origin.
- Frontend has no server-side security enforcement; API and gateway stay the security boundary.
- The frontend docs in `frontend/docs/` are not served by the runtime container.
