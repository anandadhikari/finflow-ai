-- Idempotency moves off the financial row so a key can expire without deleting the transaction that holds the
-- original response. Existing transactions keep their key for one TTL from creation (24 hours by default).
CREATE TABLE idempotency_keys (
    id              UUID         NOT NULL,
    customer_id     UUID         NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    transaction_id  UUID         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    expires_at      TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_idempotency_keys PRIMARY KEY (id),
    CONSTRAINT uq_idempotency_keys_customer_key UNIQUE (customer_id, idempotency_key),
    CONSTRAINT fk_idempotency_keys_transaction FOREIGN KEY (transaction_id) REFERENCES transactions (id)
);

CREATE INDEX idx_idempotency_keys_expiry ON idempotency_keys (expires_at);

INSERT INTO idempotency_keys (id, customer_id, idempotency_key, transaction_id, created_at, expires_at)
SELECT gen_random_uuid(), customer_id, idempotency_key, id, created_at, created_at + INTERVAL '24 hours'
FROM transactions;

ALTER TABLE transactions DROP CONSTRAINT uq_transactions_customer_idempotency;
