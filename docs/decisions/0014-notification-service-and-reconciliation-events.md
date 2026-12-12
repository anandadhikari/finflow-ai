# ADR 0014 — Reconciliation events and the notification service

**Status:** Accepted (2026-12-08)

## Context

The reconciliation engine opened exceptions for every non-match, but nobody outside the reconciliation service
was told. `reconciliation-events` existed only in the target topic list, and the notification service was still a
box in the architecture diagram. Milestone 17 requires the sixth deployable to consume reconciliation exceptions
idempotently and to prove retry + DLQ behaviour for a second consumer group.

The reconciliation service had no producer and no outbox. Its run writes results, exceptions and the completed
batch in one local transaction, so an announcement must be committed in that same transaction (AGENTS.md rule 5).

## Decision

1. **Reconciliation publishes one event per opened exception.** `ReconciliationExceptionOpened` carries the
   exception id, batch id and reference, the matching result id, transaction reference, category, severity and
   both amounts (as JSON strings). It is appended through a new `outbox_events` table (Flyway `V3`) inside the
   same transaction that writes the exception, using `Propagation.MANDATORY`. Events are keyed by transaction
   reference so one transaction's events stay in order; the aggregate is the exception. A re-run of a completed
   batch returns its stored summary and publishes nothing.
2. **The outbox publisher follows the shared terminal-state design (ADR 0013).** Bounded attempts
   (`finflow.outbox.max-publish-attempts`), terminal `FAILED`, `finflow.outbox.failed` counter and an ERROR log.
   `reconciliation-service` now enables scheduling; the producer also applies `max.block.ms` so a dead broker
   cannot block a poll thread for 60 seconds.
3. **The notification service consumes `reconciliation-events` in group `notification-service`.** It creates at
   most one notification per event: `processed_events` and the notification row commit together, and
   `notifications.event_id` is unique as a second guard. Unknown event types are acknowledged, not dead-lettered;
   unreadable or incompatible payloads are not retried and go to `reconciliation-events.DLT` after bounded
   attempts.
4. **Delivery is simulated and recorded.** The notification row starts `PENDING`; after the ingestion transaction
   commits, a simulated email/webhook sender is invoked. Success marks it `SENT`; a failure increments `attempts`
   and leaves it retryable until `finflow.notification.max-attempts`, then it becomes terminal `FAILED`. A
   scheduled job retries failed rows and pending rows older than 30 seconds (covering a crash between commit and
   delivery). No transaction is held across the sender call, and `@Version` resolves a consumer/retry race.
5. **The service owns its database and exposes read-only history.** `GET /api/v1/notifications` (paginated,
   optional status filter) and `GET /api/v1/notifications/{id}` are available to `OPERATOR`, `ADMIN` and
   `SERVICE`; there is no endpoint that sends or edits a notification. It runs on port 8085, is routed by the
   gateway, is scraped by Prometheus, and has Compose and Kubernetes manifests with its own database.

`notification-events` is **not** consumed: nothing produces it, and a service publishing to a topic it also
consumes would be a self-loop rather than an integration. Delivery receipts can be added as a separate producer
slice when there is a consumer for them.

## Consequences

- Every opened reconciliation exception is announced exactly once and becomes a stored notification with an
  observable delivery outcome; an operator can list what was sent without reading another service's database.
- The notification service has its own failure domain: a notification outage cannot fail a reconciliation run,
  because the event waits in the outbox. A poison reconciliation event dead-letters instead of blocking the
  partition.
- No real email or webhook provider is configured (AGENTS.md rule 6). The sender is simulated and idempotent, so
  delivery guarantees are about state transitions and retries, not about an external provider's acknowledgement.
- Every exception creates a notification regardless of severity; severity-based routing/filtering is a follow-up.
- Integration coverage: `ReconciliationEventPublishingIntegrationTest` proves the event is published once and not
  republished on a replay; `NotificationDeliveryIntegrationTest` proves idempotent consumption, delivery, the read
  API and ignoring unknown event types. DLQ behaviour is inherited from the shared bounded error handler, which is
  the same configuration the payment and reconciliation consumers use.
