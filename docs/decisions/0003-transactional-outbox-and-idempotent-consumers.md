# ADR 0003 — Transactional outbox, idempotent consumers and the payment saga

- **Date:** 2026-12-06
- **Status:** accepted
- **Applies to:** `services/transaction-service`, `services/payment-service`

## Context

A transaction must be stored *and* announced to the payment workflow. Writing the row and sending a
Kafka record are two systems, so any code that does

```java
repository.save(transaction);
kafkaTemplate.send("transaction-events", event);   // ← a dual write
```

can leave the database changed with no event (send fails), or an event with no database row (the
transaction rolls back after the send). `AGENTS.md` rule 5 forbids this outright, and the interview
question "the transaction was saved but Kafka is down, now what?" depends on the answer being right.

Kafka also delivers *at least once*: a consumer can see the same record twice after a rebalance or a
crash between processing and commit.

## Decision

### 1. Outbox row in the same local transaction

Every state change writes its event to an `outbox_events` row inside the same database transaction as
the change. `OutboxWriter.append` is annotated `@Transactional(propagation = MANDATORY)`, so calling it
outside a transaction fails immediately instead of silently producing a half-written event.

The row stores everything needed to reconstruct the `DomainEvent` envelope:

| Column | Why |
|---|---|
| `id` | doubles as the event id, so a retried publish keeps the same identity |
| `topic` | routing decision taken by the producer, not the publisher |
| `partition_key` | Kafka record key; kept explicit because payment events are keyed by transaction id while their aggregate is the payment |
| `aggregate_id` | aggregate whose history this event belongs to |
| `event_type`, `payload` | the contract, payload as `jsonb` |
| `status`, `attempts`, `last_error`, `created_at`, `published_at` | publishing state and diagnostics |
| `trace_id`, `span_id` | trace context captured in the request thread; survives retries and will be replaced by real OpenTelemetry spans in Milestone 11 |

### 2. Polling publisher with `FOR UPDATE SKIP LOCKED`

`OutboxBatchPublisher` locks a batch of `PENDING` rows with `SELECT ... FOR UPDATE SKIP LOCKED`,
publishes each one, and marks it `PUBLISHED`. A failed publish increments `attempts`, stores
`last_error`, leaves the row `PENDING`, and stops the batch (Kafka is usually down for every row).

Consequences accepted: publishing happens while the batch holds row locks, and rows accumulate; the
history is also useful, so retention is a later operational decision rather than a correctness one.

### 3. Consumers dedupe by event id

Each consumer owns a `processed_events(event_id PRIMARY KEY, consumer_group, event_type, processed_at)`
table and inserts the marker with `INSERT ... ON CONFLICT (event_id) DO NOTHING` **in the same
transaction as the business change**. A redelivered event either finds the marker and does nothing, or
the whole transaction rolls back and the retry re-applies it exactly once.

The marker is recorded for events the consumer deliberately ignores (for example the Payment Service
ignoring a status change the Transaction Service published for its own readers), so an ignorable event
does not keep coming back.

### 4. Ordering by key, not by hope

Both services key records by transaction id. `TransactionCreated` (written by the Transaction Service)
and `PaymentInitiated`/`PaymentSucceeded` (written by the Payment Service) travel on different topics, so
cross-topic order is still not guaranteed. The transaction state machine therefore accepts
`CREATED → SUCCESS|FAILED` as well as `CREATED → PROCESSING → SUCCESS|FAILED`: a fast payment outcome
arriving before the intermediate status event cannot wedge the aggregate.

### 5. Bounded retries, then a dead-letter topic

`DefaultErrorHandler` with `FixedBackOff(2000 ms, 2 attempts)` retries a failing record three times in
total and then publishes it to `<topic>.DLT`. Malformed JSON is registered as non-retryable and goes
straight to the DLT, because retrying it cannot help.

### 6. The gateway is idempotent per attempt

The simulated gateway receives `gatewayReference:attemptNumber` as its idempotency key. A retried event
or a retried Kafka record reuses the same key for the same attempt, so a charge is never duplicated.

### 7. Saga is choreography, not orchestration

There is no central orchestrator:

```
transaction-service                    payment-service
  create → outbox: TransactionCreated ──► consume, insert payment PENDING
                                         outbox: PaymentInitiated ──► consume, status = PROCESSING
                                         charge gateway
                                         outbox: PaymentSucceeded ──► consume, status = SUCCESS
                                          (or PaymentFailed)        (or FAILED)
```

Deterministic Java code owns every status transition. Nothing in the AI layer can change one.

## Rejected alternatives

- **Publish inside the service transaction without an outbox.** Rejected: a dual write; a Kafka failure
  either loses the event or fails a stored transaction.
- **Kafka transactions (`KafkaTransactionManager`).** Rejected for now: it couples the database
  transaction to Kafka availability and does not solve the "database committed, process died before
  send" window without an outbox anyway.
- **`LISTEN/NOTIFY` or CDC (Debezium).** Rejected: an extra infrastructure component for a portfolio
  project that already has a working outbox, and Debezium is not in the allowed stack.
- **Dedupe in Redis.** Rejected: Redis is not the source of truth (`AGENTS.md` §3.2), and a Redis flush
  would re-apply events.

## Consequences

- The core flow survives Kafka being down: transactions commit, outbox rows stay `PENDING`, and they are
  published when the broker returns.
- Consumers are safe under at-least-once delivery; the cost is one extra table and one extra statement
  per handled event.
- A payment that completed after the transaction was cancelled is compensated through `RefundRequested` /
  `PaymentRefunded` and the transaction records `refundedAt` while staying `CANCELLED`. The refund is a separate
  flow, not a state change of the cancelled transaction; see ADR 0012.
- The DLT is written but not replayed by a tool yet; replay is manual and untracked until Milestone 4+
  work adds an authorized, audit-logged replay action.
