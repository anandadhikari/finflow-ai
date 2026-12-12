# ADR 0005 — Exception resolution is one-shot and audited

- **Date:** 2026-12-06
- **Status:** accepted
- **Applies to:** `services/reconciliation-service`

## Context

The reconciliation engine raises one exception per non-matching result. Operators need to see that queue
filtered (`status`, `severity`, `category`, `batchId`) and to close items once they have investigated them.

`AGENTS.md` §11 requires exception resolution to be authorized and audit-logged. JWT authentication and role
checks are Milestone 8, so authorization cannot be enforced yet.

## Decision

### 1. Resolution is the audit record

`PATCH /api/v1/reconciliation/exceptions/{id}` closes an `OPEN` exception and writes `resolution_notes`,
`resolved_by` and `resolved_at` on the row in the same statement. There is no separate audit table for this
action: the resolution fields are write-once (see below), so the row is its own trail. The service also logs one
structured line per resolution with the exception id, operator, category, batch and transaction reference —
identifiers only, no customer data.

### 2. Resolution happens once

A second resolution returns `409 Conflict` (`ExceptionAlreadyResolvedException`) instead of overwriting the first
operator's explanation. `version` (`@Version`, added in `V2`) makes two operators resolving at the same instant
a conflict too: the second transaction's update matches no row and becomes a 409, not a silent last-write-wins.

Resolution is flushed before the response is built so that conflict surfaces while handling the request rather
than at commit time.

Rejected alternative: allowing re-resolution and keeping history in an audit table. That is a larger model
(exception *state machine* with transitions) and no requirement asks for reopening yet.

### 3. The operator comes from `X-Operator-Id` for now

Until JWT exists there is no authenticated principal, so the endpoint requires an `X-Operator-Id` header
(`[A-Za-z0-9._@-]{3,100}`) and stores it as `resolved_by`. This is an identity **placeholder**, not
authorization: anyone who can reach the port can name themselves. Milestone 8 replaces the header with the JWT
subject and adds the role check, and the stored value stays the same shape.

This limitation is recorded in `README.md` and in the AGENTS open questions rather than hidden.

### 4. Listing filters compose with AND

`GET /api/v1/reconciliation/exceptions` is paginated and newest first, with optional `status`, `severity`,
`category` and `batchId`. Filters are built as a JPA `Specification`, so absent filters add no predicate at all
(no `:param is null or …` typing games). Each page costs two queries: the page of exceptions and one batched
lookup of their results for `batchId` and `transactionReference` — no N+1.

`category` is free text because it stores the match status name (`AMOUNT_MISMATCH`, `MISSING_INTERNAL`, …); an
unknown value simply matches nothing.

## Consequences

- Every closed exception has an operator, a timestamp and a reason, and cannot be silently changed.
- `IGNORED` exists in the enum and the database check; it is set by `PATCH .../{id}/ignore` (ADR 0021) and can
  be reopened by `PATCH .../{id}/reopen` (ADR 0026). A "dismiss as expected"
  action would be the next small slice if operations asks for it.
- The audit trail is per row, so there is no history of *who looked at* an exception without resolving it, and
  no assignment workflow beyond the existing `assigned_to` column.
