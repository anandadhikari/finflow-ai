-- Exception resolution audit and concurrent-resolution guard.
-- resolved_by records who resolved an exception (an operator id until JWT lands in Milestone 8); version makes
-- two operators resolving the same exception a conflict instead of a silent overwrite.
ALTER TABLE reconciliation_exceptions
    ADD COLUMN resolved_by VARCHAR(100),
    ADD COLUMN version     BIGINT NOT NULL DEFAULT 0;

CREATE INDEX idx_exceptions_created ON reconciliation_exceptions (created_at DESC);
