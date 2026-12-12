-- Reopening a closed exception is an explicit, audited transition.
-- The exception row returns to OPEN with the resolution fields cleared; this table keeps why, by whom and from
-- which terminal state, so reopening cannot erase the earlier resolution from the audit trail.
CREATE TABLE reconciliation_exception_reopen_audit (
    id              UUID         NOT NULL,
    exception_id    UUID         NOT NULL,
    previous_status VARCHAR(20)  NOT NULL,
    reason          VARCHAR(1000) NOT NULL,
    reopened_by     VARCHAR(100) NOT NULL,
    reopened_at     TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_reconciliation_exception_reopen_audit PRIMARY KEY (id),
    CONSTRAINT fk_reconciliation_exception_reopen_audit_exception
        FOREIGN KEY (exception_id) REFERENCES reconciliation_exceptions (id),
    CONSTRAINT ck_reconciliation_exception_reopen_audit_status
        CHECK (previous_status IN ('RESOLVED', 'IGNORED'))
);

CREATE INDEX idx_exception_reopen_audit_exception
    ON reconciliation_exception_reopen_audit (exception_id, reopened_at DESC);
