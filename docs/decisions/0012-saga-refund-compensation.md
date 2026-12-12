# ADR 0012 — Compensate a payment that settles after cancellation

**Status:** Accepted (2026-12-07)

## Context

Cancellation is allowed only while a transaction is still `CREATED`, but the payment for that transaction is
created asynchronously from `TransactionCreated` and may already be in flight. A payment can therefore settle
after the cancel. Until this decision the Transaction Service logged that case and kept `CANCELLED`, leaving a
customer charged for a cancelled transaction and an operator to refund by hand. Milestone 17 requires a real
compensation path with an event and a documented terminal state.

The services already communicate through Kafka, both own their data, and both write events through the
transactional outbox. The refund must not introduce a synchronous cross-service call or a dual write, and a
redelivery must not refund twice.

## Decision

Compensate through two choreographed events:

1. The Transaction Service consumes `PaymentSucceeded`. If the transaction is `CANCELLED` and has no refund yet,
   it writes `RefundRequested` to `transaction-events` (outbox, in the same transaction as the dedupe marker)
   and does not change the status.
2. The Payment Service consumes `RefundRequested`, calls the refund adapter outside any database transaction,
   moves the payment `SUCCEEDED → REFUNDED`, stores `refunded_at` and `refund_reference`, and writes
   `PaymentRefunded` to `payment-events` in the same local transaction.
3. The Transaction Service consumes `PaymentRefunded` and records `refunded_at` on the transaction. The status
   remains the terminal `CANCELLED`.

The refund adapter is part of the existing `PaymentGatewayClient`, so the same Resilience4j circuit breaker that
guards charges also guards refunds: an open circuit throws `GatewayUnavailableException`, the Kafka consumer
retries, and nothing is marked refunded until the adapter answers.

Idempotency:

- `processed_events` dedupes both new event types per consumer group.
- The refund reference is derived from the payment's gateway reference (`<reference>-R`), so replaying the
  adapter call cannot create a second credit; the payment row is updated with that reference.
- `refunded_at` is written once. A redelivered `PaymentRefunded` or `RefundRequested` for an already refunded
  payment is acknowledged without another adapter call or outbox event.

Two additive migrations (`transactions.refunded_at`, `payments.refunded_at` / `payments.refund_reference` and the
`REFUNDED` status check) carry the new state; no applied migration was edited.

## Consequences

- The saga now has a compensation story that is observable in both services and in the API: a transaction stays
  `CANCELLED` with `refundedAt`, and its payment ends `REFUNDED` with a refund reference.
- `RefundRequested` is emitted only from a `PaymentSucceeded`, which is written after the payment is already
  `SUCCEEDED`; a refund request for any other payment status is treated as an invariant violation and dead-letters
  for investigation rather than silently doing nothing.
- This compensates a settlement that raced a cancellation. ADR 0024 later added cancellation from `PROCESSING`
  and a user-initiated `POST /api/v1/transactions/{id}/refund` for a `SUCCESS` transaction, so those cases no
  longer remain open; this ADR still defines only the race compensation.
- The refund is simulated (deterministic reference, no partial refunds and no refund failure codes) like the
  charge adapter. A real gateway would add its own refund statuses and reconciliation.
- Two new event types join the wire contract. Consumers ignore unknown types, so the addition is backward
  compatible for services that do not handle them yet.
