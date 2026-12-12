# ADR 0015 — Idempotency key TTL and cleanup

## Status
Accepted (2026-12-08)

## Context
The transaction service keyed idempotency on a unique `(customer_id, idempotency_key)` column of the
`transactions` table. A key therefore lived forever: a client could replay a response indefinitely, and a key
that was ever used could never be reused, even years later. There was no way to forget a key without deleting
the financial row that carried it.

## Decision
Move the idempotency lock into its own `idempotency_keys` table that points at the transaction:

- `idempotency_keys(customer_id, idempotency_key)` is unique and is the lock.
- `transaction_id` references `transactions(id)`; the transaction keeps the original response.
- Each lock carries `expires_at = created_at + finflow.idempotency.ttl` (default `PT24H`).
- `TransactionService.create` replays only while the lock is unexpired; an expired lock is cleared and a new
  transaction is created with the same key.
- `IdempotencyCleanupJob` deletes expired locks on `finflow.idempotency.cleanup-interval-ms` (default one hour)
  without touching `transactions`.
- Concurrent inserts still lose the unique constraint on `idempotency_keys` and are resolved to the winner's
  transaction.

## Consequences
- Idempotency replay is bounded in time; the original response remains readable by id after expiry.
- A key can be reused after expiry, which matches client expectations for short-lived retry windows.
- Cleanup is a single `DELETE ... WHERE expires_at < now`, batched by the scheduler; volume is bounded by
  request rate times TTL.
- Flyway `V5` backfills one lock per existing transaction with a 24-hour TTL and drops the old unique
  constraint on `transactions`.

## Alternatives considered
- Deleting the transaction with the key: rejected, financial history must survive.
- Keeping the key on the transaction with a nullable/expiry column: rejected, it complicates the financial row
  and still couples retention to the aggregate.
