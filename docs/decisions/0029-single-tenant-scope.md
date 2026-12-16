# ADR 0029 — The platform stays single-tenant

- **Date:** 2026-12-16
- **Status:** Accepted
- **Related:** ADR 0023 (section 3), ADR 0028

## Context

Milestone 19 listed "per-tenant rate limiting / multi-tenancy only if the project pivots toward SaaS". The owner
chose to keep the platform single-tenant and to record the decision. Several parts of the codebase assume one
tenant:

- Each service owns one database (`finflow_transaction`, `finflow_payment`, ...), and Flyway manages that
  database directly. There is no tenant column, no tenant schema and no tenant routing.
- A token has one subject and one set of roles (`OPERATOR`, `ADMIN`, `SERVICE`); there is no tenant claim.
- The gateway rate limit counts one window per caller (subject or remote address), not per tenant.
- Events carry no tenant identifier, so a consumer would not know which tenant's data an event belongs to.
- The AI assistant retrieves from one shared knowledge base, filtered only by role.

Adding multi-tenancy would touch the schema of every service, every token, every event contract, the outbox and
the rate limiter. It is not a small local change.

## Decision

1. The platform is single-tenant. It is a portfolio/reference implementation that runs in one deployment for one
   organisation.
2. Do not add a `tenant_id` column, tenant claim, tenant schema or per-tenant rate limit.
3. Keep single-tenant as the documented scope boundary, not as a gap that is half-built. The existing scope notes
   in ADR 0023 (section 3) and the README remain valid.
4. If the project later pivots toward SaaS, multi-tenancy needs its own ADR and a migration plan, covering the
   schema, tokens, events and rate limiting together.

## Consequences

- No code change is needed now; the schema, tokens, events and rate limiter stay as they are.
- One deployment serves one organisation. Two organisations cannot share one deployment safely: they would see
  the same transactions, exceptions and knowledge documents.
- The public repository does not claim multi-tenancy or per-tenant rate limiting.
- Per-tenant rate limiting (ADR 0023 section 3) stays out of scope for the same reason.
