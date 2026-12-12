# ADR 0026 — Reopening a closed exception is a separate, audited transition

**Date:** 2026-12-12
**Status:** Accepted

## Context

Assignment, resolution and ignoring were implemented, but a closed exception could not return to the work queue.
ADR 0021 recorded reopening as deliberately unimplemented because it needs a deliberate transition and an audit
event. In practice an operator sometimes closes the wrong item, or the gateway sends a correction after the
exception was marked `IGNORED`. Without an endpoint that needs a database edit, which is unauditable and easy to
get wrong.

The exception row stores only the latest state: `resolutionNotes`, `resolvedBy` and `resolvedAt`. Clearing them
to reopen would erase the record of who closed the item and why.

## Decision

1. Add `PATCH /api/v1/reconciliation/exceptions/{id}/reopen` with a required, trimmed, length-bounded `reason`.
   It accepts `RESOLVED` and `IGNORED` and returns the exception to `OPEN`.
2. Clear `resolutionNotes`, `resolvedBy` and `resolvedAt` on the exception row, because the exception is open
   again and those fields describe a closed item.
3. Write `reconciliation_exception_reopen_audit` (Flyway `V7`) in the same transaction with the exception id, the
   previous status, the reason, the JWT subject and the time. This keeps the history that the row must clear.
4. Reject an `OPEN` exception with `409` and an unknown id with `404`; validation failures answer `400` with the
   shared error shape. The `@Version` column makes a reopen racing a close a `409` instead of a lost update.
5. Require `OPERATOR` or `ADMIN`, like every other exception action; the existing `PATCH
   /api/v1/reconciliation/exceptions/**` rule already covers the new path.

## Consequences

- A mistaken close is recoverable without SQL, and the reason and previous state stay attributable.
- The exception row no longer shows the earlier resolution, but the audit table does; reporting that needs the
  full history must join `reconciliation_exception_reopen_audit` rather than read the row alone.
- Reopen does not publish an event and does not change the underlying reconciliation result. It moves a work item,
  not a financial fact, so rule 1 and the outbox rules are unaffected.
- An exception can be closed and reopened repeatedly; each reopen writes its own audit row, and each close still
  writes its own resolution fields.
