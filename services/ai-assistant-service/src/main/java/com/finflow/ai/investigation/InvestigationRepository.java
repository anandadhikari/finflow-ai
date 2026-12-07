package com.finflow.ai.investigation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Audit log of every investigation (AGENTS.md §8): append-only, one row per request. */
@Repository
public class InvestigationRepository {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public InvestigationRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public void insert(StoredInvestigation investigation) {
        jdbc.update("""
                INSERT INTO ai_investigations
                    (id, exception_id, question, category, summary, possible_causes, recommended_actions, facts,
                     retrieved_context, sources, model_name, degraded, created_at)
                VALUES
                    (:id, :exceptionId, :question, :category, :summary, cast(:causes as jsonb),
                     cast(:actions as jsonb), cast(:facts as jsonb), cast(:context as jsonb),
                     cast(:sources as jsonb), :modelName, :degraded, :createdAt)
                """,
                new MapSqlParameterSource()
                        .addValue("id", investigation.id())
                        .addValue("exceptionId", investigation.exceptionId())
                        .addValue("question", investigation.question())
                        .addValue("category", investigation.category())
                        .addValue("summary", investigation.summary())
                        .addValue("causes", write(investigation.possibleCauses()))
                        .addValue("actions", write(investigation.recommendedActions()))
                        .addValue("facts", investigation.factsJson())
                        .addValue("context", write(investigation.contextLines()))
                        .addValue("sources", write(investigation.sources()))
                        .addValue("modelName", investigation.modelName())
                        .addValue("degraded", investigation.degraded())
                        .addValue("createdAt", Timestamp.from(investigation.createdAt())));
    }

    public Optional<StoredInvestigation> findById(UUID id) {
        List<StoredInvestigation> rows = jdbc.query("""
                        SELECT id, exception_id, question, category, summary, possible_causes, recommended_actions,
                               facts, retrieved_context, sources, model_name, degraded, created_at
                        FROM ai_investigations
                        WHERE id = :id
                        """,
                new MapSqlParameterSource("id", id),
                (resultSet, row) -> new StoredInvestigation(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("exception_id", UUID.class),
                        resultSet.getString("question"),
                        resultSet.getString("category"),
                        resultSet.getString("summary"),
                        read(resultSet.getString("possible_causes")),
                        read(resultSet.getString("recommended_actions")),
                        read(resultSet.getString("sources")),
                        read(resultSet.getString("retrieved_context")),
                        resultSet.getString("facts"),
                        resultSet.getString("model_name"),
                        resultSet.getBoolean("degraded"),
                        resultSet.getTimestamp("created_at").toInstant()));
        return rows.stream().findFirst();
    }

    private String write(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (Exception failure) {
            throw new IllegalStateException("Could not serialise the investigation", failure);
        }
    }

    private List<String> read(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST);
        } catch (Exception unreadable) {
            return List.of();
        }
    }
}
