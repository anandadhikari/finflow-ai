# ADR 0024 — Backlog completion: requeue, refunds, receipts and aggregate answers

## Context

The remaining implementation backlog had independent gaps: a `FAILED` outbox row needed SQL to retry, only
`CREATED` transactions could be cancelled, notifications had no delivery receipt, settlement match totals had no
event, operator questions about totals had no endpoint, the CSV parser rejected quoted fields and header order,
database plans were undocumented, and Kubernetes had no graceful-shutdown budget.

## Decision

1. **Outbox requeue is an audited ADMIN action in each producing service.** Transaction, payment and
   reconciliation expose `POST /api/v1/admin/outbox/{owner}/requeue` with a bounded `eventIds` list. Only a
   terminal `FAILED` row moves back to `PENDING`, its attempt counter restarts and its last error is cleared.
   Missing or non-failed rows are counted and left unchanged. Every attempt writes `outbox_requeue_audit`
   (`REQUEUED` or `SKIPPED`, with the admin and time). The path names the owning service because each service
   owns its own table; all three routes precede the generic `/api/v1/admin/**` gateway route.
2. **Cancellation and refund are separate state changes.** `POST /transactions/{id}/cancel` accepts `CREATED`
   and `PROCESSING`; a `PROCESSING` payment that settles later is compensated by the existing
   `RefundRequested` path. `POST /transactions/{id}/refund` accepts `SUCCESS`, moves the transaction to terminal
   `CANCELLED` and requests compensation immediately. `refundedAt` records the gateway confirmation. A second
   refund or cancel is `409`.
3. **Every producer publishes through an outbox, including notification receipts.** The notification service
   now has `notification_outbox` (Flyway `V3`) and publishes `NotificationSent` or
   `NotificationDeliveryFailed` with `NotificationReceiptPayload`. Delivery is a webhook POST when
   `NOTIFICATION_WEBHOOK_URL` is set, Spring Mail when `NOTIFICATION_EMAIL_FROM` and `SPRING_MAIL_HOST` are set,
   and a logged simulated delivery otherwise.
4. **Settlement totals are published.** A completed run writes `SettlementBatchCompleted` to
   `settlement-events` with the batch reference, source, business date, total/matched/unmatched counts and the
   exceptions opened by that run. It carries no AI interpretation.
5. **Portfolio questions are deterministic.** `GET /reconciliation/exceptions/insights` computes open counts by
   severity/category and the change against the preceding window. `POST /ai/questions` answers the three
   aggregate operator questions from those facts; `generatedBy` says the answer is deterministic, and no model
   is asked to do arithmetic.
6. **CSV parsing follows RFC 4180 quoting and maps headers by name.** A quoted field may contain commas,
   newlines and doubled quotes. A header row may be in any order; without a header the canonical order is
   required. Validation and line-number reporting are unchanged.
7. **Graceful shutdown is configured.** Every service uses `server.shutdown=graceful` with a 20 s phase budget;
   Kubernetes deployments allow 30 s and sleep 5 s in `preStop` so the endpoint leaves rotation before the
   process stops.

## Consequences

- Requeue and refund actions are attributable and bounded. Requeueing is safe because the outbox row id is the
  event id and consumers dedupe it.
- A settled refund is a real API, not only a race-compensation path. The transaction remains `CANCELLED`, which
  keeps the existing saga and projection semantics.
- Receipt events make delivery observable outside the notification database; the topic has no consumer in this
  repository yet, which is acceptable because the event contract is now stable.
- The aggregate answerer does not claim model quality. A versioned evaluation corpus and harness now check the
  investigation contract and grounding in CI (ADR 0025); live-model accuracy remains unmeasured.
- Quoted CSV removes a source-format failure that previously required a code change.
- `docs/database/` now carries the schema overview and `EXPLAIN (ANALYZE, BUFFERS)` examples required by
  AGENTS.md §5.5. No plan in that document is a benchmark claim.
