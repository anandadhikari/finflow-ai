# FE-0004 — Authentication and token session handling

- **Date:** 2026-12-17
- **Status:** Accepted
- **Scope:** login, token storage, refresh, logout, role guards
- **Backend references:** ADR 0007, ADR 0030, gateway `TokenController`/`TokenService`

## Context

The gateway issues RS256 access tokens (default 15 minutes) and refresh tokens (default 8 hours)
from `POST /api/v1/auth/token`; refresh rotates the pair and revokes the old refresh token; logout
revokes the presented pair via Redis. Refresh/logout return `503` when Redis is down; login still
works. CORS has `allowCredentials=false` and the refresh token is returned in a JSON body (no
HttpOnly cookie support). The UI needs a session that survives page reload in the same tab,
supports concurrent API calls, and handles role-based pages for OPERATOR and ADMIN.

## Decision

1. **Access token in memory** in the auth store; never persisted to localStorage/sessionStorage/URL/
   logs.
2. **Refresh token in `sessionStorage`** (`finflow.auth.refresh_token`), tab-scoped and cleared on
   tab close/logout. Do not use `localStorage` or Zustand persist middleware for tokens.
3. **Single-flight refresh:** on `401` from non-auth endpoints, one refresh request is shared by
   concurrent callers; each original request is replayed once with the new bearer token. On refresh
   failure (`401`), clear session/cache and redirect to `/login?reason=session-expired`. Never
   refresh on `401` from auth endpoints or loop after replay.
4. **Bootstrap:** on app load, if `sessionStorage` has a refresh token, refresh once before
   rendering protected routes. On `401` clear token; on `503`/network show login with retry notice
   (no automatic refresh loop). Refresh token remains for explicit user retry, then cleared on
   failure/logout.
5. **Logout:** call `POST /api/v1/auth/logout` with bearer (if present) and refresh token body, then
   always clear session, query cache and `sessionStorage` in `finally`; show a warning if the
   server call failed (revocation unconfirmed).
6. **Role guards:** `RequireAuth` and `RequireRole` control UI routes/nav (OPERATOR vs ADMIN,
   ADMIN superset). Backend remains the security boundary; handle `403` with a permission state.
   `SERVICE` never used by UI.
7. Username/roles displayed from login/token response; JWT payload decoded only for display/expiry
   hints, never treated as verified by the client.

## Alternatives considered

- **localStorage for refresh token:** persists across tabs/sessions and increases XSS exposure;
  rejected in favour of tab-scoped sessionStorage.
- **Memory-only refresh token (re-login every reload):** safest storage but poor operator UX;
  rejected for now; bootstrap refresh gives reload continuity.
- **HttpOnly cookie/BFF session:** stronger XSS resistance but requires backend changes (cookie
  auth, credentials CORS, CSRF protection); recorded as a future option, not available now.
- **Silent access-token refresh by timer:** clock skew/background throttling issues; reactive
  refresh on 401 + bootstrap is simpler; expiry hint only for UI.

## Consequences

- Positive: no token persistence beyond tab-scoped refresh; reload works; concurrent 401s do not
  trigger refresh storms; logout is resilient to Redis outage.
- Negative/risk: `sessionStorage` is readable by JavaScript, so XSS controls in SECURITY.md (no
  raw HTML, CSP, dependency hygiene) are essential. Logout revokes only the current pair (backend
  limitation); no sign-out-everywhere endpoint. Redis outage restricts refresh/logout (backend
  returns 503; UI explains).
- Tests must cover single-flight refresh, replay-once, auth-endpoint exclusions, bootstrap states
  and logout on 503.
