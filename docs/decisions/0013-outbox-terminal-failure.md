# ADR 0013 — A terminal state for outbox rows that cannot be published

**Status:** Accepted (2026-12-08)

## Context

Both services publish committed events through a transactional outbox. The publisher retries every `PENDING`
row on each poll, which is what lets an API answer `201` while Kafka is down and still deliver the event once
the broker recovers. Until this decision the retries were unbounded and a failure produced only a `WARN` line:
an event that could never be published — a poison payload, a topic that no longer exists, a broker that stays
down past the incident — remained `PENDING` forever. Nobody was paged, and the row looked healthy in the table.

Milestone 17 requires that an outbox row which cannot be published reaches a terminal state and is observable,
so the retry loop cannot hide a stuck financial event.

## Decision

Add a third outbox status, `FAILED`, and bound the publish attempts:

1. Each failed publish increments `attempts` and stores `last_error` as before; the row stays `PENDING` so the
   next poll retries it.
2. When `attempts` reaches `finflow.outbox.max-publish-attempts` (default **100**, overridable with
   `OUTBOX_MAX_PUBLISH_ATTEMPTS`), the attempt marks the row terminal `FAILED`. The publisher logs that attempt
   at `ERROR` with the event id, event type and aggregate id and increments the Micrometer counter
   `finflow.outbox.failed`.
3. `FAILED` rows are not selected by `lockPending`, which already filters `status = 'PENDING'`, so a terminal
   row is never published or retried again.
4. Flyway `V4` in both databases replaces the status check constraint with
   `CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))`. The row is retained, so the table still holds the
   aggregate's full event history and the terminal row can be investigated after the fact.
5. The payment producer now applies `finflow.kafka.producer-max-block-ms` (default 5000 ms), matching the
   transaction producer. Without it `KafkaTemplate.send` could block a poll thread for the client's 60 s default,
   which made the attempt budget unusable during an outage.

Recovery is deliberately manual for now: after investigating, an operator can requeue a row with

```sql
UPDATE outbox_events
SET status = 'PENDING', attempts = 0, last_error = NULL
WHERE id = '<event-id>' AND status = 'FAILED';
```

Requeueing is safe because the outbox row id is the Kafka event id and consumers dedupe it in
`processed_events`; a row that was actually delivered before being marked failed would be acknowledged as a
duplicate. An authorized admin endpoint that performs this requeue with an audit row is a follow-up, not part
of this slice.

## Consequences

- An outbox row can no longer sit `PENDING` silently for an unbounded time. The counter is the alert signal and
  the ERROR line carries the identifiers needed to act.
- The budget is a retry count, not a deadline: with the default 1 s poll interval and failures that return
  quickly it is reached in roughly two minutes, while a slow send timeout stretches it. A Kafka outage longer
  than the budget therefore leaves rows `FAILED` rather than `PENDING`; they must be requeued after the broker
  returns. That is a deliberate trade-off — a visible failure over a silent one — and the default is high enough
  to ride out ordinary restarts and short outages.
- `OutboxRecoveryIntegrationTest` continues to exercise the recovery path within the budget; the new
  `OutboxTerminalFailureIntegrationTest` (transaction) and `PaymentOutboxTerminalFailureIntegrationTest`
  (payment) pause the broker, spend a budget of two attempts and assert the row becomes `FAILED`, the counter
  increments, and the row is not published late after the broker resumes.
- Only `FAILED` rows need operator attention; `PUBLISHED` and `PENDING` rows behave exactly as before.
