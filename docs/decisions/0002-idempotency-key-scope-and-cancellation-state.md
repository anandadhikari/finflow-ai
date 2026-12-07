# ADR 0002: Idempotency keys are scoped per customer; cancellation adds a terminal CANCELLED state

- Status: Accepted
- Date: 2026-12-06

## Context

`AGENTS.md` requires `POST /api/v1/transactions` to take an `Idempotency-Key` header and list the key as
"unique within merchant/customer scope", but left the scope undecided (Open Questions). It also left
cancellation states undefined while `/api/v1/transactions/{id}/cancel` was in the API contract.

The Transaction Service now has a PostgreSQL schema, so the uniqueness rule has to exist as a constraint,
and the cancel endpoint needs a target state before code can be written.

## Decision

- The constraint is `UNIQUE (customer_id, idempotency_key)`, and lookups use both columns.
  A key reused by a different customer is a different request and never returns another customer's
  transaction.
- A replayed key returns the original transaction with HTTP 200. A request that creates a transaction
  returns 201. The response body is identical either way.
- A concurrent duplicate insert loses the unique-constraint race inside its own short transaction
  (`TransactionWriter`), rolls back, and the service answers with the winner's row. The caller never
  receives two transactions for one key.
- Cancellation adds `CANCELLED`, reachable only from `CREATED`. Cancelling `PROCESSING`, `SUCCESS` or
  `FAILED` returns 409. Optimistic locking (`version`) rejects a concurrent status change.

## Consequences

- Clients must namespace idempotency keys per customer. A merchant-wide scope would need a new Flyway
  migration that replaces the composite unique constraint.
- Cancelling an in-flight payment belongs to the payment saga (compensation), not to this endpoint.
  When the payment workflow exists, a cancellation request for a `PROCESSING` transaction must be
  modelled as a command, not as a status write.
- The `transactions` table is the only place that decides status. No Kafka consumer or LLM may write it
  directly; later transitions arrive as events handled by this service.
