# Query plans — Transaction Service (2026-12-13)

These plans were measured, not written from memory. They come from a throwaway PostgreSQL 16 container with
the real Flyway migrations (`V1`–`V4`) and seeded data: 200,000 transactions, 50,000 outbox rows. The project
database was not touched.

Reproduce with:

```bash
docker run -d --name finflow-explain -e POSTGRES_PASSWORD=explain -e POSTGRES_DB=finflow -p 55432:5432 postgres:16
# apply services/transaction-service/src/main/resources/db/migration/V1..V4
docker exec -i finflow-explain psql -U postgres -d finflow < scripts/database/seed-for-explain.sql
docker exec -i finflow-explain psql -U postgres -d finflow < scripts/database/explain-analyze.sql
```

## 1. List one customer's transactions, newest first, filtered by status

```sql
SELECT * FROM transactions
WHERE customer_id = '...' AND status = 'SUCCESS'
ORDER BY created_at DESC LIMIT 20;
```

```
Limit  (cost=0.42..161.22 rows=20) (actual time=0.019..0.233 rows=20)
  ->  Index Scan using idx_transactions_customer on transactions
        Index Cond: (customer_id = '...')
        Filter: (status = 'SUCCESS')
        Rows Removed by Filter: 38
Execution Time: 0.258 ms
```

`idx_transactions_customer (customer_id, created_at DESC)` serves both the filter and the order, so the page
cost stays flat as the table grows. The status filter is applied as a residual check; it removed 38 rows here.

## 2. Look up one transaction by its public reference

```
Index Scan using uq_transactions_ref on transactions
  Index Cond: (transaction_ref = 'TXN-SEED000000000042')
Execution Time: 0.033 ms
```

The unique constraint is the index; a point lookup is a single index scan with 4 buffer hits.

## 3. Outbox publisher claims a batch of PENDING rows

```sql
SELECT * FROM outbox_events WHERE status = 'PENDING'
ORDER BY created_at LIMIT 50 FOR UPDATE SKIP LOCKED;
```

```
Limit
  ->  LockRows
        ->  Index Scan using idx_outbox_unpublished on outbox_events
              Filter: (status = 'PENDING')
Execution Time: 0.083 ms
```

The partial index `idx_outbox_unpublished (created_at) WHERE status = 'PENDING'` holds only unpublished rows, so
the publisher scans 50 rows even with 45,000 published rows in the table.

## 4. Stuck-transaction monitor counts old PROCESSING rows

```sql
SELECT count(*) FROM transactions
WHERE status = 'PROCESSING' AND updated_at < now() - interval '5 minutes';
```

```
Aggregate
  ->  Bitmap Heap Scan on transactions
        Recheck Cond: (status = 'PROCESSING')
        Filter: (updated_at < now() - interval '5 minutes')
        Rows Removed by Filter: 1
        Heap Blocks: exact=3846
        ->  Bitmap Index Scan on idx_transactions_status_created
Execution Time: 12.447 ms
```

The query uses `idx_transactions_status_created` for the status and checks `updated_at` on the heap. Here 33,332
of 200,000 rows were `PROCESSING`, so it read 3,846 heap blocks. In a real table the `PROCESSING` set is small
and the same query is cheaper. If the monitor ever shows up in the slow log, the next step is an index on
`(status, updated_at)`; this run does not need it.

## 5. Retention job deletes old PUBLISHED rows

```sql
DELETE FROM outbox_events WHERE status = 'PUBLISHED' AND published_at < now() - interval '7 days';
```

```
Delete on outbox_events
  ->  Seq Scan on outbox_events
        Filter: (status = 'PUBLISHED' AND published_at < now() - interval '7 days')
        Rows Removed by Filter: 5,000
        Buffers: shared hit=46,516
Execution Time: 32.603 ms
```

This is a sequential scan by design: the job runs hourly and removes most of the table. A 32 ms scan of 50,000
rows is acceptable, and the partial index cannot help a delete that removes 90% of the rows. On a far larger
outbox, the job should delete in bounded batches so one run does not hold a long transaction.
