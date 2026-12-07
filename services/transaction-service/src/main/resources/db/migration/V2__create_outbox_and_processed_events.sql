-- Outbox rows written in the same local transaction as the state change they describe (rule 5 in AGENTS.md).
-- topic/partition_key/trace_id/span_id/attempts/last_error are additions to the AGENTS.md column list: the
-- publisher needs to know where an event goes and how it is keyed, keep one stable trace across retries, and
-- report why a row is stuck.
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

-- One row per event this consumer group has already applied. Deduplication is by event id, so
-- redelivery of a Kafka record never applies a business effect twice.
CREATE TABLE processed_events (
    event_id        UUID         NOT NULL,
    consumer_group  VARCHAR(100) NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    processed_at    TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_processed_events PRIMARY KEY (event_id)
);
