-- Audit trail for authorized dead-letter replays of reconciliation-events (AGENTS.md §4, §11).
CREATE TABLE dlt_replay_audit (
    id             UUID         NOT NULL,
    source_topic   VARCHAR(100) NOT NULL,
    dlt_topic      VARCHAR(100) NOT NULL,
    record_key     VARCHAR(100),
    record_offset  BIGINT,
    partition      INTEGER,
    replayed_by    VARCHAR(100) NOT NULL,
    replayed_at    TIMESTAMPTZ  NOT NULL,
    status         VARCHAR(20)  NOT NULL,
    error_message  VARCHAR(500),

    CONSTRAINT pk_dlt_replay_audit PRIMARY KEY (id),
    CONSTRAINT ck_dlt_replay_audit_status CHECK (status IN ('REPLAYED', 'FAILED'))
);

CREATE INDEX idx_dlt_replay_audit_replayed_at ON dlt_replay_audit (replayed_at DESC);
