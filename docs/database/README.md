# Database Guide

FinFlow uses one PostgreSQL 16 instance locally with one database per service. Each service owns its schema and
migrations; no service reads another service's tables. This guide records the tables that matter for query
performance and the `EXPLAIN (ANALYZE, BUFFERS)` commands used to check them.

The examples assume the local Compose database:

```bash
docker compose exec postgres psql -U finflow -d finflow_transaction
```

## Transaction Service (`finflow_transaction`)

| Table | Purpose | Important indexes |
| --- | --- | --- |
| `transactions` | Transaction aggregate | `(status, created_at DESC)`, `(customer_id, created_at DESC)`, unique `(customer_id, idempotency_key)` |
| `outbox_events` | Transactional outbox | primary key, `status` scan for `PENDING` |
| `idempotency_keys` | Replay window per customer | unique `(customer_id, idempotency_key)` |
| `processed_events` | Consumer dedupe | primary key `event_id` |

Search by customer and status:

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM transactions
WHERE customer_id = '00000000-0000-0000-0000-000000000000'
  AND status = 'SUCCESS'
ORDER BY created_at DESC
LIMIT 20;
```

The planner should use `idx_transactions_customer` and stop after the limit. A sequential scan means the table is
small enough that an index would not help, or the statistics are stale (`ANALYZE transactions;`).

Outbox polling:

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM outbox_events
WHERE status = 'PENDING'
ORDER BY created_at
LIMIT 50
FOR UPDATE SKIP LOCKED;
```

This is intentionally a small indexed scan. `SKIP LOCKED` is what lets several publisher pods share the table
without publishing the same row twice. If the plan sorts a large set, check that `status` is selective and that
`outbox_events` is being vacuumed.

## Payment Service (`finflow_payment`)

| Table | Purpose | Important indexes |
| --- | --- | --- |
| `payments` | Payment aggregate, unique per transaction | unique `transaction_id`, unique `gateway_reference` |
| `payment_attempts` | Gateway attempt history | `(payment_id, attempt_number)` |
| `outbox_events` | Payment events | `status` scan for `PENDING` |

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM payment_attempts
WHERE payment_id = '00000000-0000-0000-0000-000000000000'
ORDER BY attempt_number;
```

## Reconciliation Service (`finflow_reconciliation`)

| Table | Purpose | Important indexes |
| --- | --- | --- |
| `settlement_batches` | One uploaded file per source/date/checksum | unique `batch_reference` |
| `settlement_records` | Parsed settlement lines | `(batch_id, external_reference)` |
| `reconciliation_results` | One finding per record | `(batch_id, match_status)`, unique `(batch_id, transaction_reference)` |
| `reconciliation_exceptions` | Operator work queue | `(status, severity, created_at DESC)`, unique `reconciliation_result_id` |
| `reconciliation_exception_reopen_audit` | Every reopen of a closed exception (previous state, reason, operator) | `(exception_id, reopened_at DESC)` |
| `internal_transactions` | Projection of transaction events | `transaction_ref`, `(status, occurred_at)` |
| `outbox_events` | Reconciliation events | `status` scan for `PENDING` |

Open high-severity queue:

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM reconciliation_exceptions
WHERE status = 'OPEN'
  AND severity = 'HIGH'
ORDER BY created_at DESC
LIMIT 20;
```

The queue is small by design; if this scans, verify the composite index exists and run `ANALYZE
reconciliation_exceptions;`.

Projection lookup during a run:

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM internal_transactions
WHERE transaction_ref IN ('TXN-1', 'TXN-2');
```

The `transaction_ref` index should turn this into an index scan. A batch with thousands of references is still
bounded by the upload limit.

## Notification Service (`finflow_notification`)

| Table | Purpose | Important indexes |
| --- | --- | --- |
| `notifications` | One row per consumed event | unique `event_id`, `(status, created_at DESC)` |
| `notification_outbox` | Delivery receipt events | `status` scan for `PENDING` |
| `processed_events` | Consumer dedupe | primary key `event_id` |

Retry scan:

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM notifications
WHERE status IN ('PENDING', 'FAILED')
  AND attempts < 3
ORDER BY created_at
LIMIT 50;
```

## Reading a plan

- `Seq Scan` on a small table is normal; it is only a problem when the table is large and the predicate is
  selective.
- `Index Scan` / `Bitmap Heap Scan` with `Rows Removed by Filter` close to the rows returned means the index is
  doing its job.
- Large `actual time` in a nested loop over the outbox usually means a missing index or an unbounded batch; the
  batch size is capped by `OUTBOX_BATCH_SIZE`.
- Plans change with data volume. Record the date, row counts and the exact SQL when adding a measurement to this
  document; do not copy a plan from a different dataset.
