# 0023 — HS256 without refresh/revocation remains the scoped authentication model

**Date:** 2026-12-09
**Status:** Superseded in part on 2026-12-14: decision 1 (HS256 with a shared secret) and decision 2 (no RS256) no
longer hold. Tokens are RS256, the private key reaches only the gateway and the AI assistant, and every other
service holds the public key alone (`docs/operations/secrets.md`). Superseded further on 2026-12-17: refresh
tokens and access-token revocation are now implemented (ADR 0030), so the "no refresh token or revocation" part
of decision 1 and the matching consequences below no longer hold. Multi-tenancy and per-tenant rate limiting
(decision 3) stay out of scope.

## Context

Milestone 19 asked for "refresh tokens and revocation, or an explicit documented decision not to implement" and
"HS256 shared secret → RS256 or an external IdP, if a security-depth story is wanted". The platform currently
issues one-hour HS256 tokens from the gateway, validated by every service with the shared secret (ADR 0007).

Refresh tokens and revocation are not a small local change:

- Refresh requires a token store, rotation, reuse detection and a new client flow; the platform has no client
  application, so there is nothing to exercise the flow end to end.
- Revocation requires shared state that every service consults on every request (or short-lived tokens plus a
  refresh service). That is a new dependency on the request path and a new availability failure mode.
- RS256 moves the private key to the issuer and publishes a verification key. Every service's decoder, the
  Compose/Kubernetes secret wiring, the tests and the token endpoint change together, and a key distribution
  story is needed for anything beyond a single local cluster.

The project is a portfolio/reference implementation running locally. None of these is required to demonstrate the
financial correctness, outbox, idempotency or reconciliation guarantees the project is about.

## Decision

1. Keep HS256 with a shared secret, one-hour TTL, and no refresh token or revocation for this scoped release.
   This is documented as a limitation, not presented as production-grade authentication.
2. Do not implement RS256 or an external IdP at this time. ADR 0007 records the target production shape: RS256
   with the private key only in the issuer, or an external IdP.
3. Multi-tenancy and per-tenant rate limiting are also out of scope until the project actually pivots toward
   SaaS; the current rate limit is per caller (subject or remote address). See ADR 0029 for the single-tenant
   scope decision.
4. If any of these is taken up, it needs its own ADR and a migration/rollout plan. None of them is half-built in
   the codebase.

## Consequences

- Token theft is bounded by the one-hour TTL, and a compromised `JWT_SECRET` allows minting any role. The secret
  is supplied through the environment and is not committed; production deployments must treat it as a high-value
  secret and rotate it with a coordinated restart.
- There is no "sign out everywhere", no refresh rotation and no per-token deny list.
- The scope decision is explicit, so the Milestone 19 checkbox can be closed as "decided not to implement"
  rather than silently left open.
