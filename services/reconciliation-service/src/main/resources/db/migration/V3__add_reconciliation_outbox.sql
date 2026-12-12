CREATE TABLE outbox_events (
    id           UUID         NOT NULL,
    topic        VARCHAR(100) NOT NULL,
    partition_key VARCHAR(100) NOT NULL,
    aggregate_id UUID         NOT NULL,
    event_type   VARCHAR(100) NOT NULL,
    payload      JSONB        NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    trace_id     VARCHAR(32)  NOT NULL,
    span_id      VARCHAR(16)  NOT NULL,
    attempts     INTEGER      NOT NULL DEFAULT 0,
    last_error   VARCHAR(500),
    created_at   TIMESTAMPTZ  NOT NULL,
    published_at TIMESTAMPTZ,

    CONSTRAINT pk_outbox_events PRIMARY KEY (id),
    CONSTRAINT ck_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at) WHERE status = 'PENDING';
