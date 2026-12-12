# 0021 — Assignment and IGNORED are explicit exception lifecycle actions

**Date:** 2026-12-09
**Status:** Accepted

## Context

The exception work queue could only be resolved. `assigned_to` existed in the schema but no endpoint set it, and
the `IGNORED` status existed in the enum and database check but nothing could reach it. Operations therefore
could not route an item to a person, and had to mark a known-benign exception `RESOLVED` even though nothing had
been fixed.

## Decision

1. `PATCH /api/v1/reconciliation/exceptions/{id}/assignment` with `{"assignedTo": "..."}` sets the assignee.
   The value is required, trimmed and length-bounded; it is a directory identifier, not a foreign key.
2. `PATCH /api/v1/reconciliation/exceptions/{id}/ignore` with `{"resolutionNotes": "..."}` closes the exception
   as `IGNORED`, records the notes, the JWT subject as `resolvedBy` and the resolution timestamp.
3. Both actions apply only while the exception is `OPEN`. Any later attempt returns `409`, the same optimistic
   concurrency rule as resolution, and the `version` column moves on every write.
4. Both endpoints require `OPERATOR` or `ADMIN`. The operator identity comes from the JWT subject, not a
   client-supplied header, consistent with resolution.
5. `IGNORED` remains a terminal state for reporting. It is distinct from `RESOLVED` so dashboards can separate
   "fixed" from "expected and dismissed".

## Consequences

- The work queue can be triaged without a schema change: the existing columns now have an API path.
- Assignee strings are not validated against a user directory because the directory is configuration
  (`AUTH_*`), not a table. A typo is stored as-is; the audit value is the authenticated actor, not the assignee.
- Reassigning an open exception is allowed (the last write wins under the optimistic lock). Reopening an
  `IGNORED` or `RESOLVED` exception was left out of this decision and is now defined by ADR 0026: an explicit
  endpoint clears the resolution fields and writes a separate reopen audit.
- Integration tests cover assignment, resolution after assignment, the `409` on a second action, ignoring an open
  exception, ignoring it twice, validation of blank notes and a missing exception (`404`).
