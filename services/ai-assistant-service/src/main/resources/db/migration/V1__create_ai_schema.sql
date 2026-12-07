-- pgvector lives in this database only (AGENTS.md §2: no separate vector database).
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE knowledge_documents (
    id            UUID         NOT NULL,
    document_name VARCHAR(200) NOT NULL,
    document_type VARCHAR(50)  NOT NULL,
    content       TEXT         NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_knowledge_documents PRIMARY KEY (id),
    CONSTRAINT uq_knowledge_documents_name UNIQUE (document_name)
);

-- 768 dimensions because the embedding model is nomic-embed-text; changing the model means a new migration.
CREATE TABLE document_chunks (
    id            UUID         NOT NULL,
    document_id   UUID         NOT NULL,
    chunk_index   INTEGER      NOT NULL,
    chunk_content TEXT         NOT NULL,
    embedding     vector(768)  NOT NULL,
    metadata      JSONB        NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_document_chunks PRIMARY KEY (id),
    CONSTRAINT fk_document_chunks_document FOREIGN KEY (document_id) REFERENCES knowledge_documents (id),
    CONSTRAINT uq_document_chunks_index UNIQUE (document_id, chunk_index)
);

CREATE INDEX idx_document_chunks_embedding ON document_chunks
    USING hnsw (embedding vector_cosine_ops);

-- Audit log of every AI request/response (AGENTS.md §8). The verified facts and the model answer are stored
-- separately so a reader can always tell what came from the database and what came from the model.
CREATE TABLE ai_investigations (
    id                  UUID          NOT NULL,
    exception_id        UUID          NOT NULL,
    question            VARCHAR(1000) NOT NULL,
    category            VARCHAR(40),
    summary             TEXT,
    possible_causes     JSONB         NOT NULL,
    recommended_actions JSONB         NOT NULL,
    facts               JSONB         NOT NULL,
    retrieved_context   JSONB         NOT NULL,
    sources             JSONB         NOT NULL,
    model_name          VARCHAR(100)  NOT NULL,
    degraded            BOOLEAN       NOT NULL,
    created_at          TIMESTAMPTZ   NOT NULL,

    CONSTRAINT pk_ai_investigations PRIMARY KEY (id)
);

CREATE INDEX idx_ai_investigations_exception ON ai_investigations (exception_id, created_at DESC);
