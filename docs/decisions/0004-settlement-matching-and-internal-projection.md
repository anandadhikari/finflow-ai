# ADR 0004 — Settlement matching, the internal-transaction projection and idempotent batch runs

- **Date:** 2026-12-06
- **Status:** accepted
- **Applies to:** `services/reconciliation-service`

## Context

Reconciliation needs two sides of the same money: what the settlement source reports and what the platform
believes it processed. The settlement side is a CSV uploaded by an operator. The internal side belongs to the
Transaction Service, and `AGENTS.md` rule 2 forbids reading another service's database.

The engine must also be safe to re-run: an operator will re-upload a corrected file, or run the same batch
twice, and neither may duplicate results or exceptions (`AGENTS.md` §7).

## Decision

### 1. Match against a projection, not another service's tables

The Reconciliation Service keeps `internal_transactions`, a read model fed only by `transaction-events`
(`TransactionCreated` inserts, `TransactionStatusChanged` / `TransactionCancelled` update the status). It is a
projection, never a source of truth, and it can be rebuilt by replaying `transaction-events` from offset 0.

Consequences accepted: the projection lags the Transaction Service by the outbox poll interval plus consumer
latency, so a reconciliation run started seconds after a transaction is created can see the previous status.
The status is stored with the result, so this is visible rather than silent.

Rejected alternatives:

- **Query the Transaction Service's database.** Violates rule 2 and couples the two services' schemas.
- **Synchronous call to `GET /api/v1/transactions`.** Cannot filter by reference today, and a batch of 10 000
  settlement records would mean 10 000 HTTP calls.
- **Copy the whole table on a schedule.** More moving parts than an event-fed projection and still stale.

### 2. Deterministic matching with a fixed rule order

`SettlementMatcher` is a pure component: no clock, no I/O, no AI. Per settlement record, in order:

| # | Condition | Result |
|---|---|---|
| 1 | reference appears more than once in the batch | `DUPLICATE_SETTLEMENT` |
| 2 | no internal transaction with the reference | `MISSING_INTERNAL` |
| 3 | currency differs | `AMOUNT_MISMATCH` |
| 4 | amount differs (`BigDecimal.compareTo`) | `AMOUNT_MISMATCH` |
| 5 | internal transaction not `SUCCESS` | `PENDING_TRANSACTION` |
| 6 | settlement source says `PENDING` | `PENDING_SETTLEMENT` |
| 7 | otherwise | `MATCHED` |

Then every internal `SUCCESS` transaction inside the batch's business date that no record references becomes
`MISSING_IN_SETTLEMENT`.

Duplicate references are never auto-matched, even when the amounts look right: two settlement lines for one
transaction is exactly the case a human has to look at.

A currency difference is reported as `AMOUNT_MISMATCH` because the amounts are not comparable anyway; the
reason string names both currencies.

Severity is derived in one place: `AMOUNT_MISMATCH`/`MISSING_INTERNAL` → `HIGH`,
`MISSING_IN_SETTLEMENT`/`DUPLICATE_SETTLEMENT` → `MEDIUM`, `PENDING_TRANSACTION`/`PENDING_SETTLEMENT` → `LOW`.

### 3. Uploads and runs are idempotent by construction

- **Upload:** the batch reference is `BATCH-` + the first 16 hex of `sha256(source | business_date | file)`.
  Re-uploading identical content returns the original batch with `200 OK`; a racing duplicate loses the
  unique constraint and returns the winner's row.
- **Ingestion is all-or-nothing.** One invalid row rejects the whole file with every offending line number, so a
  batch can never hold a partial file that reconciles against incomplete data.
- **Run:** the batch row is locked (`SELECT … FOR UPDATE`) for the run, and results and exceptions are written
  in the same transaction that marks the batch `COMPLETED`. A completed batch returns its stored summary
  instead of reconciling again.
- **Durability:** a unique partial index on `settlement_record_id` and another on
  `(batch_id, transaction_reference)` for record-less results make a duplicate result a database error rather
  than a silent double-count. `reconciliation_exceptions` has a unique `reconciliation_result_id`.

### 4. CSV format is strict on purpose

```
external_reference,transaction_reference,amount,currency,settlement_status
SET-1001,TXN-AB68208F6BB74E73,2500.00,INR,SETTLED
```

No quoted fields, so a stray comma is an error instead of a silently shifted row. `amount` must be positive
with at most two decimals and fit `NUMERIC(19,2)`; `currency` is `[A-Z]{3}`; `settlement_status` is `SETTLED`
or `PENDING`. Uploads are capped by `finflow.settlement.max-records` (10 000) and by the multipart size limit.

## Consequences

- Reconciliation never writes to another service's data and stays correct when the Transaction Service is down.
- Results are reproducible: the same batch and the same projection always produce the same findings.
- Re-running a batch is a no-op. Refreshing a batch after new data means uploading a new file, which is a new
  batch with its own history — deliberate, because reconciliation is an audit trail, not a cache.
- `reconciliation-events` is **not published yet**; the notification and AI services that consume it arrive in
  later milestones.
