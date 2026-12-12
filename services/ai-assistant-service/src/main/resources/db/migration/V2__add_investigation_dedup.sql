-- A repeated identical question for the same exception can reuse the previous non-degraded answer for a short
-- TTL instead of re-embedding the query and calling the model again. Old rows keep a null hash, so they are
-- never reused; the nullable column also makes the migration safe on an existing audit log.
ALTER TABLE ai_investigations ADD COLUMN question_hash VARCHAR(64);
ALTER TABLE ai_investigations ADD COLUMN cached BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_ai_investigations_dedup
    ON ai_investigations (exception_id, question_hash, created_at DESC);
