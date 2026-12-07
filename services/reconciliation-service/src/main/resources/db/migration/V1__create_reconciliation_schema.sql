CREATE TABLE settlement_batches (
    id                UUID         NOT NULL,
    batch_reference   VARCHAR(64)  NOT NULL,
    source            VARCHAR(50)  NOT NULL,
    business_date     DATE         NOT NULL,
    file_checksum     VARCHAR(64)  NOT NULL,
    total_records     INTEGER      NOT NULL DEFAULT 0,
    matched_records   INTEGER      NOT NULL DEFAULT 0,
    unmatched_records INTEGER      NOT NULL DEFAULT 0,
    status            VARCHAR(30)  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL,
    completed_at      TIMESTAMPTZ,

    CONSTRAINT pk_settlement_batches PRIMARY KEY (id),
    -- source + business date + file content: re-uploading the same file is the same batch
    CONSTRAINT uq_settlement_batches_reference UNIQUE (batch_reference),
    CONSTRAINT ck_settlement_batches_status CHECK (status IN ('RECEIVED', 'COMPLETED'))
);

CREATE TABLE settlement_records (
    id                    UUID           NOT NULL,
    batch_id              UUID           NOT NULL,
    external_reference    VARCHAR(64)    NOT NULL,
    transaction_reference VARCHAR(50)    NOT NULL,
    amount                NUMERIC(19, 2) NOT NULL,
    currency              VARCHAR(3)     NOT NULL,
    settlement_status     VARCHAR(20)    NOT NULL,
    created_at            TIMESTAMPTZ    NOT NULL,

    CONSTRAINT pk_settlement_records PRIMARY KEY (id),
    CONSTRAINT fk_settlement_records_batch FOREIGN KEY (batch_id) REFERENCES settlement_batches (id),
    CONSTRAINT uq_settlement_records_external UNIQUE (batch_id, external_reference),
    CONSTRAINT ck_settlement_records_amount CHECK (amount > 0),
    CONSTRAINT ck_settlement_records_status CHECK (settlement_status IN ('SETTLED', 'PENDING'))
);

CREATE INDEX idx_settlement_external_ref ON settlement_records (external_reference);
CREATE INDEX idx_settlement_records_batch ON settlement_records (batch_id);

CREATE TABLE reconciliation_results (
    id                    UUID           NOT NULL,
    batch_id              UUID           NOT NULL,
    settlement_record_id  UUID,
    transaction_reference VARCHAR(50)    NOT NULL,
    match_status          VARCHAR(30)    NOT NULL,
    mismatch_reason       VARCHAR(255),
    expected_amount       NUMERIC(19, 2),
    actual_amount         NUMERIC(19, 2),
    created_at            TIMESTAMPTZ    NOT NULL,

    CONSTRAINT pk_reconciliation_results PRIMARY KEY (id),
    CONSTRAINT fk_reconciliation_results_batch FOREIGN KEY (batch_id) REFERENCES settlement_batches (id),
    CONSTRAINT fk_reconciliation_results_record FOREIGN KEY (settlement_record_id)
        REFERENCES settlement_records (id),
    CONSTRAINT ck_reconciliation_results_status CHECK (match_status IN (
        'MATCHED', 'AMOUNT_MISMATCH', 'MISSING_INTERNAL', 'MISSING_IN_SETTLEMENT',
        'DUPLICATE_SETTLEMENT', 'PENDING_TRANSACTION', 'PENDING_SETTLEMENT'))
);

-- One result per settlement record, and at most one "missing in settlement" result per reference per batch.
-- Both indexes are what makes re-running a batch impossible to duplicate.
CREATE UNIQUE INDEX uq_reconciliation_results_record
    ON reconciliation_results (settlement_record_id) WHERE settlement_record_id IS NOT NULL;
CREATE UNIQUE INDEX uq_reconciliation_results_missing
    ON reconciliation_results (batch_id, transaction_reference) WHERE settlement_record_id IS NULL;
CREATE INDEX idx_reconciliation_results_batch ON reconciliation_results (batch_id, match_status);

CREATE TABLE reconciliation_exceptions (
    id                      UUID          NOT NULL,
    reconciliation_result_id UUID         NOT NULL,
    severity                VARCHAR(20)   NOT NULL,
    category                VARCHAR(40)   NOT NULL,
    status                  VARCHAR(20)   NOT NULL,
    assigned_to             VARCHAR(100),
    resolution_notes        VARCHAR(1000),
    created_at              TIMESTAMPTZ   NOT NULL,
    resolved_at             TIMESTAMPTZ,

    CONSTRAINT pk_reconciliation_exceptions PRIMARY KEY (id),
    CONSTRAINT fk_reconciliation_exceptions_result FOREIGN KEY (reconciliation_result_id)
        REFERENCES reconciliation_results (id),
    CONSTRAINT uq_reconciliation_exceptions_result UNIQUE (reconciliation_result_id),
    CONSTRAINT ck_reconciliation_exceptions_severity CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH')),
    CONSTRAINT ck_reconciliation_exceptions_status CHECK (status IN ('OPEN', 'RESOLVED', 'IGNORED'))
);

CREATE INDEX idx_exceptions_status_severity ON reconciliation_exceptions (status, severity);

-- Read model of the Transaction Service's transactions, fed only by transaction-events. The service owns no
-- transaction data of its own and never queries another service's database (AGENTS.md rule 2).
CREATE TABLE internal_transactions (
    id              UUID           NOT NULL,
    transaction_ref VARCHAR(50)    NOT NULL,
    customer_id     UUID           NOT NULL,
    amount          NUMERIC(19, 2) NOT NULL,
    currency        VARCHAR(3)     NOT NULL,
    status          VARCHAR(30)    NOT NULL,
    occurred_at     TIMESTAMPTZ    NOT NULL,
    updated_at      TIMESTAMPTZ    NOT NULL,

    CONSTRAINT pk_internal_transactions PRIMARY KEY (id),
    CONSTRAINT uq_internal_transactions_ref UNIQUE (transaction_ref)
);

CREATE INDEX idx_internal_transactions_status ON internal_transactions (status, occurred_at);

CREATE TABLE processed_events (
    event_id        UUID         NOT NULL,
    consumer_group  VARCHAR(100) NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    processed_at    TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_processed_events PRIMARY KEY (event_id)
);
