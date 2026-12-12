CREATE TABLE projection_rebuild_audit (
    id             UUID         NOT NULL,
    requested_by   VARCHAR(100) NOT NULL,
    status         VARCHAR(20)  NOT NULL,
    events_applied BIGINT       NOT NULL DEFAULT 0,
    failed_events  BIGINT       NOT NULL DEFAULT 0,
    error_message  VARCHAR(500),
    started_at     TIMESTAMPTZ  NOT NULL,
    completed_at   TIMESTAMPTZ,

    CONSTRAINT pk_projection_rebuild_audit PRIMARY KEY (id),
    CONSTRAINT ck_projection_rebuild_status CHECK (status IN ('STARTED', 'COMPLETED', 'FAILED'))
);

CREATE INDEX idx_projection_rebuild_started ON projection_rebuild_audit (started_at DESC);
