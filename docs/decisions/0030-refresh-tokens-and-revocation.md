# 0030 — Refresh tokens and token revocation at the gateway

**Date:** 2026-12-17
**Status:** Accepted. Supersedes the "no refresh token or revocation" part of ADR 0023 and updates the limitation
recorded in ADR 0007. An external IdP remains the production target.

## Context

ADR 0023 left refresh tokens and revocation out of scope because the platform had no shared state every service
could consult, no client application to exercise a refresh flow, and a one-hour access token. The owner chose to
close that gap. The constraints that remain are the ones in ADR 0023: backends stay stateless, Redis is never the
source of financial truth, and a Redis outage must not take normal authentication down.

## Decision

1. **Two signed token types.** Access tokens keep the default lifetime `JWT_TTL`, now `PT15M`. A refresh token
   has its own lifetime `JWT_REFRESH_TTL` (default `PT8H`). Both are RS256 tokens issued only by the gateway and
   carry `token_use` (`access` or `refresh`). The shared decoder used by every service accepts only access tokens,
   so a refresh token cannot be presented as a bearer token, and the gateway's refresh decoder accepts only
   refresh tokens. Access tokens issued before the claim existed have no `token_use` value and remain valid until
   they expire.
2. **Refresh tokens are self-contained.** A refresh token is a signed JWT with its own `jti` and lifetime, not a
   random value stored server-side. Issuing one on login needs no Redis write, so login keeps working when Redis
   is down, as before. The gateway stores only revoked ids, never a token.
3. **Revocation is a Redis deny list keyed by token id.** `finflow:auth:revoked:<jti>` holds `1` with a TTL equal
   to the token's remaining lifetime, so the list cannot grow past the tokens that are still valid. A gateway
   filter rejects an authenticated access token whose `jti` is on the list with the shared `401` body.
4. **Refresh rotates and revokes atomically.** `POST /api/v1/auth/refresh` validates the refresh token, checks the
   user still exists in the directory, then claims the old `jti` with `SET NX` and the remaining TTL. A second
   use, including a concurrent one, finds the claim taken and gets `401` like any invalid refresh token. The new
   pair is then issued. Both refresh and logout fail closed with `503` when Redis cannot be reached, because a
   skipped write would make a rotated token reusable.
5. **Logout revokes the presented pair.** `POST /api/v1/auth/logout` revokes the `jti` of a valid bearer access
   token (when present) and of the refresh token in the body (when present), then answers `204`. Expired or
   unknown tokens are ignored so the call is idempotent: the caller just wants to sign out.
6. **Backends stay stateless.** Only the gateway consults the deny list. Backend services reject refresh tokens and
   verify signature, issuer, expiry and `token_use`, and otherwise do not depend on Redis. In deployments the
   backend Services are ClusterIP and the Compose ports are loopback-only, so clients reach them only through the
   gateway.

## Failure behaviour

| Situation | Result |
|---|---|
| Redis is down: login | works; a refresh token is issued without touching Redis |
| Redis is down: refresh or logout | `503` with the shared error body; nothing is silently revoked or reused |
| Redis is down: any other authenticated request | accepted if the token itself is valid; Redis failure is logged; a revoked token could be accepted until it expires (at most `JWT_TTL`, `PT15M` by default) |
| Client presents a refresh token as a bearer token | `401` at the gateway and at every backend service |
| Client tries an access token at `/refresh` | `401` |
| Client reuses a rotated refresh token | `401`; the replacement pair is not affected |

## Consequences and limits

- New environment variables on the gateway: `JWT_TTL` (default `PT15M`, was `PT1H`) and `JWT_REFRESH_TTL`
  (default `PT8H`). Kubernetes `configmap.yaml` carries `JWT_TTL: PT15M`.
- All six services need the updated `common/security` module so a refresh token is rejected everywhere.
- Refresh tokens are stateless: the gateway cannot list active sessions, and logout revokes one token pair, not
  every session of a user. There is no "sign out everywhere" endpoint.
- Key rotation still invalidates all access and refresh tokens at once; it remains the emergency lever
  (`docs/operations/secrets.md`).
- A client reaching a backend directly could use a revoked access token until it expires; the gateway is the
  enforcement point for revocation, and the short access-token lifetime bounds the exposure.
- An external identity provider remains the production target (ADR 0007).
