# Frontend Security

Date: 2026-12-17. Scope: browser client security. The backend remains responsible for authentication
and authorization; the frontend must not weaken it or leak credentials. Related: backend ADR 0007
(JWT issuing/roles), ADR 0030 (refresh tokens and revocation), backend `docs/api/README.md` CORS
section, ADR 0029 (single-tenant).

## 1. Threat model summary

Assets: user credentials, access and refresh tokens, transaction/payment/reconciliation/notification
data, AI investigations and runbook content, admin operations. Main risks for this SPA:

- XSS stealing tokens or performing actions as the operator.
- Token leakage through logs, URLs, browser storage, screenshots or error reports.
- Client-side role hiding mistaken for security.
- CSRF: not applicable to bearer-header API with no cookies, but must stay true if auth changes.
- Sensitive data in browser storage/client conveniences or clipboard.
- Supply-chain risk from dependencies or unsafe HTML rendering.
- AI output injection (model text containing HTML/script or misleading claims).
- Misconfiguration of CORS/CSP/headers in deployment.

## 2. Authentication and token handling

Backend facts (from ADR 0030 and gateway code):
- `POST /api/v1/auth/token` returns `{accessToken, refreshToken, tokenType, expiresIn, roles}`.
- Access token lifetime default 15 min (`JWT_TTL`); refresh token default 8 h (`JWT_REFRESH_TTL`).
- Access token in `Authorization: Bearer`; refresh token only sent to `POST /api/v1/auth/refresh`
  (and logout body). Refresh token is rejected as a bearer token.
- Refresh rotates the pair and revokes the old refresh token; reuse returns `401`.
- Logout revokes the presented access and refresh pair; it does not revoke other sessions.
- Refresh and logout return `503` when Redis is down; login still works.
- CORS allows only configured origins (default `http://localhost:5173`), exact methods/headers, no
  cookies (`allowCredentials=false`).

Frontend storage decision:
- **Access token: memory only** (Zustand auth store, never persisted). It dies on reload.
- **Refresh token: `sessionStorage`** key `finflow.auth.refresh_token`. This is tab-scoped and
  cleared when the tab closes, reducing exposure compared with `localStorage` and shared between
  tabs. Login response roles/username are kept in memory; on reload, bootstrap refresh recovers
  them (the refresh response returns new tokens and roles).
- **No token in URL, cookie, localStorage, IndexedDB, logs, analytics, source maps or screenshots.**
- Trade-off to state clearly: `sessionStorage` is readable by JavaScript, so a successful XSS can
  steal the refresh token. The backend has no HttpOnly cookie session; CORS has credentials off and
  refresh tokens are JSON bodies. A stronger future design is a BFF or API change to set an
  HttpOnly/Secure/SameSite cookie and add CSRF protection. That is a backend change and needs an
  ADR; until then, strict XSS controls below are essential and refresh token lifetime is bounded by
  `JWT_REFRESH_TTL` (8 h). Do not move tokens to localStorage for convenience.
- Treat tokens as opaque strings in UI; never display them. Debug logging must redact
  `Authorization`, request/response bodies on auth endpoints, headers, and tokens. Disable Axios
  debug logging in production; no Sentry/analytics scripts are added.
- Decode JWT payload (`sub`, `roles`, `exp`, `jti`, `token_use`) only for display/hints; never claim
  the client verifies the signature and never use decoded claims alone for protection. Auth
  decisions use backend responses and the `roles` claim from the token response; backend enforces.

Session handling rules:
- Single-flight refresh on `401` for non-auth endpoints; replay original request once; if refresh
  fails (`401`/`400`), clear session and redirect to `/login?reason=session-expired`.
- Do not refresh on `401` from `/auth/token`, `/auth/refresh`, `/auth/logout`. Do not loop refresh
  on repeated `401` (max one attempt per request; mark request as retried).
- `503` on refresh/logout: logout clears local session regardless and shows a warning that server
  revocation could not be confirmed. Bootstrap on `503` shows a retry notice on login; do not
  hammer refresh; the refresh token remains in `sessionStorage` only for the explicit retry action.
- On logout/login of another user, clear Query cache and all auth state.
- Expiry hint only; never rely on client clock to block security decisions—the server checks expiry.

## 3. Authorization UI rules

- Navigation and controls are shown per role: ADMIN sees admin operations and knowledge upload;
  OPERATOR sees neither. `RequireRole` route guard renders forbidden for admin routes without
  ADMIN.
- The UI must still handle backend `403`: show permission message, do not retry, do not reveal
  sensitive details. UI hiding is UX only; backend security config is the control (every service
  uses role rules and `denyAll()`).
- Admin confirmations clearly state the action is audited with the user's identity.
- Never send `X-Operator-Id` or trust client-supplied actor fields; actor is the JWT subject on the
  backend. Do not offer a UI that pretends to change `resolvedBy`/`requestedBy`.
- `SERVICE` role endpoints (payment webhooks) are not exposed in the UI.

## 4. XSS and content rendering

- React escapes text by default. **Do not use `dangerouslySetInnerHTML`** anywhere in the app.
- AI answers, `summary`, `possibleCauses`, `recommendedActions`, `sources`, runbook `chunkContent`,
  notification `body`/`lastError`, `mismatchReason`, CSV error messages and event JSON are rendered
  as plain text (`white-space: pre-wrap` where needed), never as HTML or unsafe Markdown.
- `JsonViewer` uses React text nodes in `<pre>`; JSON is formatted with `JSON.stringify` and
  rendered escaped; it never injects markup. Limit very large payloads with expand/collapse and
  truncated preview; no `eval`/`Function`.
- URLs/links: only internal router links generated from known route paths and validated UUIDs.
  No dynamic external links from API data are turned into clickable `<a>` without an allowlist;
  if a future doc viewer adds links, sanitize and use `rel="noopener noreferrer"`.
- File names from uploads and backend fields are displayed as text, not injected into HTML/attributes
  unescaped.
- Avoid `window.open`; if used, `noopener,noreferrer`.

## 5. Content Security Policy and deployment headers

Planned Nginx headers (see [DEPLOYMENT.md](DEPLOYMENT.md)); adjust connect-src to the deployed API
origin and report-only first when verifying:
- `Content-Security-Policy`: `default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; connect-src 'self' <API_ORIGIN>; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'`.
  Tailwind/Radix may require inline styles (`style-src 'unsafe-inline'`) due to CSS variables/positioning;
  document that exception. No inline `<script>`; Vite production build emits external module
  scripts. Verify with browser console and CSP violations report at M8; tighten if possible.
- `X-Content-Type-Options: nosniff`
- `Referrer-Policy: strict-origin-when-cross-origin` (or `no-referrer`)
- `Permissions-Policy: camera=(), microphone=(), geolocation=(), payment=()`
- `X-Frame-Options: DENY` (plus `frame-ancestors 'none'`)
- `Strict-Transport-Security` on TLS at Ingress/edge (not on plain local HTTP)
- `Cache-Control: no-store` for `index.html`; hashed static assets immutable.

CORS is enforced by the gateway, not the frontend. Deployment must set `CORS_ALLOWED_ORIGINS` to
the exact frontend origin(s), no wildcard (backend rejects wildcard origins). Do not try to bypass
CORS with proxies that expose secrets; if same-origin routing through Ingress is used, still set the
origin correctly.

## 6. CSRF, cookies and clicks

- Current auth uses `Authorization` header from JS, not cookies. CORS has `allowCredentials=false`.
  Therefore classic CSRF is not applicable; the frontend must not add cookie auth or credentials
  mode on API calls. If a future BFF/cookie session is chosen, CSRF protection (`SameSite`,
  CSRF token, Origin checks) must be added with an ADR.
- State-changing actions require explicit POST/PATCH (never GET links) and confirm dialogs for
  destructive/financial/admin actions. Prevent accidental double-submit with disabled/busy buttons
  and idempotency key for transaction creation. The backend enforces state rules and optimistic locks.

## 7. Privacy and data minimisation

- Do not log passwords, tokens, auth headers, full API responses, full PII, or uploaded file
  contents. Console logs in production should be absent/minimal; lint rule/banned `console.log`
  except controlled error logger that strips sensitive fields.
- Do not put tokens or sensitive data in URLs; entity IDs and enum filters are acceptable. Avoid
  customerId in copyable share links if policy later restricts it; current ops URL filters include
  customerId as query param per API, but no customer names/PII exist in backend responses.
- Browser-only conveniences (recent batch ids/payment ids) store only IDs and references, not
  amounts/customer data; provide a Clear button; cleared on logout if desired (decide in M5;
  default clear on logout to avoid cross-user datastore residue? Logout clears all local caches;
  keep recent IDs only if safe; safest: clear on logout).
- No third-party analytics, ads, session replay, chat widgets or external fonts/images at runtime.
  Self-host fonts/assets. No source of external requests except configured API origin.
- Clipboard: copying IDs/references is explicit user action; toast confirms; don't auto-copy secrets.
- Error display: show backend `message` and `path`, correlation id; do not dump stack traces or raw
  server internals. For `500`, show generic message + correlation id.
- AI sources and answers may contain business info; show them only inside authenticated pages; no
  query params with question text? Question text may contain sensitive details; keep in form state,
  not URL. (Question/answer not stored in URL; reload loses it.)

## 8. File upload safety (client side)

- Settlement CSV: accept `.csv`/`text/csv`, default max 5 MB (mirror client limit; server validates
  content). AI knowledge: `.md/.markdown/.txt/.pdf`, default max 2 MB. Client validation is UX; the
  backend remains authority (`SETTLEMENT_MAX_FILE_SIZE`, `AI_MAX_FILE_SIZE`).
- Read file only to upload; do not render uploaded HTML/SVG; no preview of arbitrary files. Show
  filename as text; file name from server stored/displayed escaped by React.
- Multipart goes through Axios with browser-set boundary; do not manually set `Content-Type`.
- Do not persist uploaded files in localStorage/IndexedDB.
- For PDFs, no client-side parsing/rendering required; backend extracts text and rejects scanned
  files with `400`.

## 9. Dependency and supply-chain controls

- Commit `package-lock.json`; CI/Docker use `npm ci` (exact lockfile).
- `npm audit` reviewed at M3/M8; Dependabot/Renovate optional; no `--force`/`--legacy-peer-deps`
  bypass without documented reason.
- Keep dependencies minimal (see `TECH_STACK.md`); no random UI snippets with remote scripts.
- Pin Docker base image digest/tag at deployment time; run container as non-root Nginx user.
- Vite env variables are public in the bundle: only put API base URL, public limits and public
  flags in `VITE_*`. Never put secrets/keys/passwords. Server secrets stay in backend env/Secrets.

## 10. Security verification checklist (M7/M8)

- [x] No token/password in localStorage, URL, logs, built source maps, or test fixtures with real
      credentials. (Checked: access token is memory-only, refresh token in sessionStorage; localStorage
      holds theme and recent browser ids only; `dist/` has no `.map` files; fixtures use fake values.)
- [x] Axios debug/logging redacts Authorization and auth bodies; production build has no console
      dump of responses. (Checked: no `console.log` in `src` excluding tests.)
- [x] `dangerouslySetInnerHTML` absent (grep/CI); AI/file/JSON content rendered as text. (Grep
      count 0; XSS text-rendering tests in `src/features/ai/ai.test.tsx`.)
- [x] Single-flight refresh: concurrent 401s trigger one refresh; replay once; no refresh loop;
      failed refresh clears session; auth endpoints excluded. (Covered by `src/lib/auth/auth-helpers.test.ts`.)
- [x] Logout clears session/cache even on 503; warning shown. (Covered in `src/features/auth/auth.test.tsx`.)
- [x] Role guard blocked admin pages for operator; direct API call by operator gets `403` shown
      correctly; UI hides admin upload/nav for operator. (Covered by component tests and mocked E2E.)
- [x] CSP, nosniff, frame options, referrer policy, permissions policy present in built container
      responses (checked with curl).
- [x] CSP violations checked in browser console against a live API. The first live run blocked an
      inlined data-URL font (`font-src 'self'`); the CSP now allows `font-src 'self' data:` and the
      rerun over 17 steps had 0 console/page errors.
- [ ] CORS origin configured for deployment; preflight succeeds; disallowed origin blocked.
      (Allowed-origin preflight returned 200 on local Compose; a disallowed origin was not tested.)
- [x] Upload type/size validation shows errors; no client-side rendering of uploaded content.
      (Covered by reconciliation/AI component tests; no client-side PDF rendering.)
- [ ] No external network requests besides API origin (check network tab).
- [x] Dependency audit and final `npm ci && npm run build` clean. (`npm audit --omit=dev` reported 0
      vulnerabilities; Docker build runs `npm ci` and `npm run build`.)
