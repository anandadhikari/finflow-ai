-- Seeds a throwaway copy of the Transaction Service schema for the query-plan evidence.
-- Deterministic values only, so a reader can rerun this script and get the same plan shapes.

INSERT INTO transactions (id, transaction_ref, customer_id, amount, currency, status, payment_method,
                          idempotency_key, created_at, updated_at, version)
SELECT gen_random_uuid(),
       'TXN-SEED' || lpad(i::text, 12, '0'),
       ('00000000-0000-0000-0000-' || lpad((i % 2000)::text, 12, '0'))::uuid,
       (100 + (i % 9900))::numeric(19, 2),
       'USD',
       (ARRAY['SUCCESS', 'SUCCESS', 'SUCCESS', 'PROCESSING', 'FAILED', 'CANCELLED'])[1 + (i % 6)],
       'CARD',
       'seed-key-' || i,
       now() - (i || ' minutes')::interval,
       now() - (i || ' minutes')::interval,
       0
FROM generate_series(1, 200000) AS i;

-- One PROCESSING row is older than the monitor threshold, so query 4 has a row to count.
UPDATE transactions
SET status = 'PROCESSING', updated_at = now() - interval '2 hours'
WHERE transaction_ref = 'TXN-SEED000000000777';

INSERT INTO outbox_events (id, topic, partition_key, aggregate_id, event_type, payload, status,
                           trace_id, span_id, attempts, created_at, published_at)
SELECT gen_random_uuid(),
       'transaction-events',
       'TXN-SEED' || lpad(i::text, 12, '0'),
       gen_random_uuid(),
       'TransactionCreated',
       '{"transactionId":"seed"}'::jsonb,
       CASE WHEN i % 10 = 0 THEN 'PENDING' ELSE 'PUBLISHED' END,
       md5(i::text),
       substr(md5(i::text), 1, 16),
       0,
       now() - (i || ' minutes')::interval,
       CASE WHEN i % 10 = 0 THEN NULL ELSE now() - interval '10 days' END
FROM generate_series(1, 50000) AS i;
