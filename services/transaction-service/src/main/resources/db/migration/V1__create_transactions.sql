CREATE TABLE transactions (
    id               UUID           NOT NULL,
    transaction_ref  VARCHAR(50)    NOT NULL,
    customer_id      UUID           NOT NULL,
    amount           NUMERIC(19, 2) NOT NULL,
    currency         VARCHAR(3)     NOT NULL,
    status           VARCHAR(30)    NOT NULL,
    payment_method   VARCHAR(30)    NOT NULL,
    idempotency_key  VARCHAR(100)   NOT NULL,
    created_at       TIMESTAMPTZ    NOT NULL,
    updated_at       TIMESTAMPTZ    NOT NULL,
    version          BIGINT         NOT NULL DEFAULT 0,

    CONSTRAINT pk_transactions PRIMARY KEY (id),
    CONSTRAINT uq_transactions_ref UNIQUE (transaction_ref),
    CONSTRAINT uq_transactions_customer_idempotency UNIQUE (customer_id, idempotency_key),
    CONSTRAINT ck_transactions_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_transactions_status
        CHECK (status IN ('CREATED', 'PROCESSING', 'SUCCESS', 'FAILED', 'CANCELLED'))
);

CREATE INDEX idx_transactions_status_created ON transactions (status, created_at DESC);
CREATE INDEX idx_transactions_customer ON transactions (customer_id, created_at DESC);
