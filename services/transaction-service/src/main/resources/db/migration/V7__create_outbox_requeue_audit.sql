-- Audit every manual requeue of a terminal outbox row (AGENTS.md §4, §11).
CREATE TABLE outbox_requeue_audit (
    id           UUID         NOT NULL,
    event_id     UUID         NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    detail       VARCHAR(500),
    requeued_by  VARCHAR(100) NOT NULL,
    requeued_at  TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_outbox_requeue_audit PRIMARY KEY (id),
    CONSTRAINT ck_outbox_requeue_audit_status CHECK (status IN ('REQUEUED', 'SKIPPED'))
);

CREATE INDEX idx_outbox_requeue_audit_at ON outbox_requeue_audit (requeued_at DESC);
CREATE INDEX idx_outbox_requeue_audit_event ON outbox_requeue_audit (event_id);
