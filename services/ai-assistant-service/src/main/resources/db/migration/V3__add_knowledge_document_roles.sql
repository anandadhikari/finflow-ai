-- Retrieval is restricted by the caller's role. A document can be visible to OPERATOR, ADMIN or both; the
-- association is normalized so the vector query can join it instead of parsing a comma-separated column.
CREATE TABLE knowledge_document_roles (
    document_id UUID        NOT NULL,
    role        VARCHAR(20) NOT NULL,

    CONSTRAINT pk_knowledge_document_roles PRIMARY KEY (document_id, role),
    CONSTRAINT fk_knowledge_document_roles_document
        FOREIGN KEY (document_id) REFERENCES knowledge_documents (id) ON DELETE CASCADE,
    CONSTRAINT ck_knowledge_document_roles_role CHECK (role IN ('OPERATOR', 'ADMIN'))
);

-- Documents ingested before this migration were readable by both human roles.
INSERT INTO knowledge_document_roles (document_id, role)
SELECT id, allowed.role
FROM knowledge_documents
CROSS JOIN (VALUES ('OPERATOR'), ('ADMIN')) AS allowed(role);
