# Reconciliation batch throughput — 2026-12-08

Measured with the checked-in harness (`scripts/load-testing/reconciliation-benchmark.mjs`). Only the numbers
below were observed; nothing here is extrapolated.

## Environment

| Item | Value |
|---|---|
| Host | Windows 11, Docker Desktop, single host |
| Stack | `docker compose`: PostgreSQL 16 (pgvector image), Kafka 3.9, Redis, api-gateway, reconciliation-service |
| Reconciliation | one replica, default JVM flags (`-XX:MaxRAMPercentage=70`), Hikari pool 5 |
| Database | fresh `finflow_reconciliation`, Flyway V1–V5 |
| Load generator | Bun 1.x on the host, one upload and one synchronous `/run` at a time |
| Auth | Real operator token from `POST /api/v1/auth/token` |
| Other load | None; no other clients, no tracing collector, no AI service |

## Method

1. Generate a settlement CSV with `ROWS` rows. Every row has a unique reference that has no matching
   `internal_transactions` row.
2. `POST /api/v1/settlements/upload` (multipart) and check that `totalRecords == ROWS`.
3. Time `POST /api/v1/reconciliation/run` from request start until the response completes. Throughput is
   `ROWS / runSeconds`.
4. The 5,000-row run was the first run after startup. The 10,000-row runs followed it; the table reports both so
   the first-run effect is visible rather than hidden.

The upload time is reported separately and is **not** part of the matching throughput.

## Results

| Rows | Upload | Matching run | Rows/s | Results | Exceptions |
|---:|---:|---:|---:|---|---:|
| 5,000 | 2,596 ms | 6,661 ms | 751 | 5,000 `MISSING_INTERNAL` | 5,000 |
| 10,000 | 3,409 ms | 12,516 ms | 799 | 10,000 `MISSING_INTERNAL` | 10,000 |
| 10,000 | 3,565 ms | 10,598 ms | 944 | 10,000 `MISSING_INTERNAL` | 10,000 |

Batch status was `COMPLETED` in every run, and the exception count equals the unmatched count, so no work was
dropped. The 10,000-row runs differ by ~15%; that spread is normal for a single-host container benchmark, so the
observed range is **799–944 rows/s**, not a single precise figure.

## Limits (read before quoting)

- **Workload is 100% unmatched.** Matching has no internal transactions to compare, so every row writes one
  reconciliation result plus one exception. A match-heavy batch does less work per row and should be faster; a
  pending/duplicate mix may do more. These numbers do not describe a representative production match rate.
- **One batch at a time, one service replica.** This is batch throughput, not concurrent upload throughput and not
  the queueing behaviour of two overlapping runs. The unique batch lock serializes a second `run` for the same
  batch, and uploads are not part of the timed section.
- **Single host.** PostgreSQL, Kafka, the service and the load generator share one CPU and disk. Absolute numbers
  on separate hardware will differ; only the method and order of magnitude transfer.
- **10,000-row cap.** Ingestion rejects a file with more than 10,000 records, so larger batches were not measured.
- No profiling was done. The run time includes request parsing, the matching query, inserts for results and
  exceptions, and the response serialization; it does not isolate which dominates.

## Reproduce

```bash
# Stack (use your own dev credentials; the benchmark needs a real operator token)
JWT_SECRET=... AUTH_OPERATOR_USERNAME=... AUTH_OPERATOR_PASSWORD_HASH=... \
  docker compose up -d postgres kafka redis api-gateway reconciliation-service

TOKEN=$(curl -s -X POST http://127.0.0.1:8080/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"...","password":"..."}' | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')

JWT="$TOKEN" ROWS=10000 bun scripts/load-testing/reconciliation-benchmark.mjs
```

The harness prints the batch id, upload and run durations, rows per second and the summary returned by the
service.
