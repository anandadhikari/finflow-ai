-- Representative queries for the Transaction Service, run on a seeded copy of the schema.
-- This database is a throwaway container; the project database is never touched.

\timing off
SET statement_timeout = '30s';

ANALYZE transactions;
ANALYZE outbox_events;

\echo '=== 1. List one customer''s transactions, newest first, filtered by status'
EXPLAIN (ANALYZE, BUFFERS)
SELECT * FROM transactions
WHERE customer_id = '00000000-0000-0000-0000-000000000001'
  AND status = 'SUCCESS'
ORDER BY created_at DESC
LIMIT 20;

\echo '=== 2. Look up one transaction by its public reference'
EXPLAIN (ANALYZE, BUFFERS)
SELECT * FROM transactions WHERE transaction_ref = 'TXN-SEED000000000042';

\echo '=== 3. Outbox publisher claims a batch of PENDING rows'
EXPLAIN (ANALYZE, BUFFERS)
SELECT * FROM outbox_events
WHERE status = 'PENDING'
ORDER BY created_at
LIMIT 50
FOR UPDATE SKIP LOCKED;

\echo '=== 4. Stuck-transaction monitor counts old PROCESSING rows'
EXPLAIN (ANALYZE, BUFFERS)
SELECT count(*) FROM transactions
WHERE status = 'PROCESSING'
  AND updated_at < now() - interval '5 minutes';

\echo '=== 5. Retention job deletes old PUBLISHED rows'
EXPLAIN (ANALYZE, BUFFERS)
DELETE FROM outbox_events
WHERE status = 'PUBLISHED'
  AND published_at < now() - interval '7 days';
