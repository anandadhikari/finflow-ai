package com.finflow.ai.knowledge;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Knowledge base access through {@link NamedParameterJdbcTemplate}: pgvector's {@code vector} column and the
 * {@code <=>} cosine-distance operator do not map to JPA, so these three tables stay outside Hibernate.
 */
@Repository
public class KnowledgeRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public KnowledgeRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UUID> findDocumentIdByName(String documentName) {
        List<UUID> ids = jdbc.queryForList(
                "SELECT id FROM knowledge_documents WHERE document_name = :name",
                new MapSqlParameterSource("name", documentName),
                UUID.class);
        return ids.stream().findFirst();
    }

    public void insertDocument(UUID id, String documentName, String documentType, String content, Instant now) {
        jdbc.update("""
                INSERT INTO knowledge_documents (id, document_name, document_type, content, created_at)
                VALUES (:id, :name, :type, :content, :createdAt)
                """,
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("name", documentName)
                        .addValue("type", documentType)
                        .addValue("content", content)
                        .addValue("createdAt", Timestamp.from(now)));
    }

    public void insertDocumentRoles(UUID documentId, List<String> roles) {
        SqlParameterSource[] batch = roles.stream()
                .map(role -> (SqlParameterSource) new MapSqlParameterSource()
                        .addValue("documentId", documentId)
                        .addValue("role", role))
                .toArray(SqlParameterSource[]::new);
        jdbc.batchUpdate(
                "INSERT INTO knowledge_document_roles (document_id, role) VALUES (:documentId, :role)", batch);
    }

    public void insertChunks(List<ChunkInsert> chunks) {
        SqlParameterSource[] batch = chunks.stream()
                .map(chunk -> (SqlParameterSource) new MapSqlParameterSource()
                        .addValue("id", chunk.id())
                        .addValue("documentId", chunk.documentId())
                        .addValue("chunkIndex", chunk.chunkIndex())
                        .addValue("content", chunk.content())
                        .addValue("embedding", chunk.embeddingLiteral())
                        .addValue("metadata", chunk.metadata())
                        .addValue("createdAt", Timestamp.from(chunk.createdAt())))
                .toArray(SqlParameterSource[]::new);

        jdbc.batchUpdate("""
                INSERT INTO document_chunks
                    (id, document_id, chunk_index, chunk_content, embedding, metadata, created_at)
                VALUES (:id, :documentId, :chunkIndex, :content, cast(:embedding as vector), cast(:metadata as jsonb),
                        :createdAt)
                """, batch);
    }

    /**
     * Cosine similarity, best first, restricted to the caller's role and optionally to one document type. The
     * role join is part of the query, so a restricted document's chunks are never ranked or returned at all.
     */
    public List<SearchHit> search(String vectorLiteral, String documentType, String role, int limit) {
        String sql = """
                SELECT c.id,
                       c.chunk_content,
                       d.document_name,
                       d.document_type,
                       1 - (c.embedding <=> cast(:vector as vector)) AS similarity
                FROM document_chunks c
                JOIN knowledge_documents d ON d.id = c.document_id
                JOIN knowledge_document_roles r ON r.document_id = d.id AND r.role = :role
                """
                + (documentType == null ? "" : "WHERE d.document_type = :documentType\n")
                + """
                ORDER BY c.embedding <=> cast(:vector as vector)
                LIMIT :limit
                """;

        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("vector", vectorLiteral)
                .addValue("role", role)
                .addValue("limit", limit);
        if (documentType != null) {
            parameters.addValue("documentType", documentType);
        }

        return jdbc.query(sql, parameters, (resultSet, row) -> new SearchHit(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("document_name"),
                resultSet.getString("document_type"),
                resultSet.getString("chunk_content"),
                resultSet.getDouble("similarity")));
    }

    public record ChunkInsert(UUID id,
                              UUID documentId,
                              int chunkIndex,
                              String content,
                              String embeddingLiteral,
                              String metadata,
                              Instant createdAt) {
    }
}
