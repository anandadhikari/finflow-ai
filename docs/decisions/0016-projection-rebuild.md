# 0016 — Projection rebuild is authorized, audited and replay-idempotent

**Date:** 2026-12-09
**Status:** Accepted

## Context

`internal_transactions` is a projection of `transaction-events`, not a service-owned source of truth
(ADR 0004). A projection can drift: a consumer bug, a manual database change or a long outage can leave it
missing rows that the topic still retains. Operators needed an explicit way to rebuild it without reaching
into the reconciliation database by hand, and the rebuild itself is a destructive administrative action, so it
must be attributable and observable.

Spring Cloud Gateway MVC also routes `/api/v1/admin/**` to the payment service for DLT replay (ADR 0011). The
projection rebuild is an admin endpoint owned by the reconciliation service, so path routing had to become
specific enough to tell the two apart.

## Decision

1. `POST /api/v1/admin/projection/rebuild` is the only way to rebuild the projection. It requires the `ADMIN`
   role; the generic `OPERATOR` read rules do not apply to it.
2. The gateway declares `Path=/api/v1/admin/projection/**` **before** `Path=/api/v1/admin/**`, because the MVC
   gateway picks the first matching route. A test reads the shipped `application.yml` and fails if that order
   is reversed.
3. A rebuild is audited in `projection_rebuild_audit` (Flyway `V4`). The `STARTED` row is written before the
   projection is cleared, so an interrupted rebuild is visible rather than silent. The row is finished as
   `COMPLETED` (no failures) or `FAILED` (any unreadable or unapplied event, or an exception) with
   `requested_by`, `events_applied`, `failed_events`, `started_at` and `completed_at`.
4. The projection and dedupe tables are cleared together in one transaction. The replay then uses a fresh
   consumer group reading `transaction-events` from the beginning, and re-applies every event through the
   existing `InternalTransactionProjector`, which dedupes by event id. Replaying the same topic therefore
   converges on the same projection.
5. Rebuild failures propagate to the caller after the audit row is marked `FAILED`; the endpoint does not
   pretend a partial replay succeeded.

## Consequences

- The projector stays the single place that translates events into projection rows, so the rebuild cannot drift
  from normal consumption behaviour.
- The audit table grows with every rebuild. It is small and append-only; no retention job is needed at the
  current scale.
- While a rebuild runs, readers can see an empty or partially replayed projection. The endpoint holds no long
  database transaction (the Kafka read must not run inside one), so the window is bounded by topic size and
  the configured idle timeout.
- A permanently failing event makes the audit `FAILED` even though the rest of the projection was applied; an
  operator can inspect the log line for the event id and requeue/fix it, then rebuild again.
