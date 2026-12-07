CREATE TABLE payments (
    id                 UUID           NOT NULL,
    transaction_id     UUID           NOT NULL,
    transaction_ref    VARCHAR(50)    NOT NULL,
    customer_id        UUID           NOT NULL,
    amount             NUMERIC(19, 2) NOT NULL,
    currency           VARCHAR(3)     NOT NULL,
    gateway_reference  VARCHAR(64)    NOT NULL,
    status             VARCHAR(30)    NOT NULL,
    failure_code       VARCHAR(50),
    failure_reason     VARCHAR(255),
    attempt_number     INTEGER        NOT NULL DEFAULT 1,
    created_at         TIMESTAMPTZ    NOT NULL,
    updated_at         TIMESTAMPTZ    NOT NULL,
    version            BIGINT         NOT NULL DEFAULT 0,

    CONSTRAINT pk_payments PRIMARY KEY (id),
    -- one payment per transaction: the durable guard against charging twice on a redelivered event
    CONSTRAINT uq_payments_transaction UNIQUE (transaction_id),
    CONSTRAINT uq_payments_gateway_reference UNIQUE (gateway_reference),
    CONSTRAINT ck_payments_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_payments_status CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED'))
);

CREATE INDEX idx_payments_transaction ON payments (transaction_id);

CREATE TABLE payment_attempts (
    id               UUID         NOT NULL,
    payment_id       UUID         NOT NULL,
    attempt_number   INTEGER      NOT NULL,
    request_payload  JSONB        NOT NULL,
    response_payload JSONB,
    status           VARCHAR(30)  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_payment_attempts PRIMARY KEY (id),
    CONSTRAINT fk_payment_attempts_payment FOREIGN KEY (payment_id) REFERENCES payments (id),
    CONSTRAINT uq_payment_attempts_number UNIQUE (payment_id, attempt_number),
    CONSTRAINT ck_payment_attempts_status CHECK (status IN ('SUCCEEDED', 'FAILED'))
);

-- Transactional outbox: written in the same local transaction as the payment state change.
CREATE TABLE outbox_events (
    id             UUID         NOT NULL,
    topic          VARCHAR(100) NOT NULL,
    partition_key  VARCHAR(100) NOT NULL,
    aggregate_id   UUID         NOT NULL,
    event_type     VARCHAR(100) NOT NULL,
    payload        JSONB        NOT NULL,
    status         VARCHAR(20)  NOT NULL,
    trace_id       VARCHAR(32)  NOT NULL,
    span_id        VARCHAR(16)  NOT NULL,
    attempts       INTEGER      NOT NULL DEFAULT 0,
    last_error     VARCHAR(500),
    created_at     TIMESTAMPTZ  NOT NULL,
    published_at   TIMESTAMPTZ,

    CONSTRAINT pk_outbox_events PRIMARY KEY (id),
    CONSTRAINT ck_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED'))
);

CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at) WHERE status = 'PENDING';
CREATE INDEX idx_outbox_aggregate ON outbox_events (aggregate_id, created_at);

CREATE TABLE processed_events (
    event_id        UUID         NOT NULL,
    consumer_group  VARCHAR(100) NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    processed_at    TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_processed_events PRIMARY KEY (event_id)
);
