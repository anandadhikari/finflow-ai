package com.finflow.common.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Canonical JSON mapper for {@link DomainEvent}.
 * Instants are written as ISO-8601 strings. Unknown envelope fields are rejected.
 * The mapper is thread-safe and shared.
 */
public final class DomainEventMapper {

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private DomainEventMapper() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    public static String write(DomainEvent event) throws JsonProcessingException {
        if (event == null) {
            throw new IllegalArgumentException("event must not be null");
        }
        return MAPPER.writeValueAsString(event);
    }

    public static DomainEvent read(String json) throws JsonProcessingException {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("json must not be blank");
        }
        return MAPPER.readValue(json, DomainEvent.class);
    }

    /**
     * Converts a payload record into the JSON the outbox stores and Kafka carries.
     */
    public static JsonNode toPayload(Object payload) {
        if (payload == null) {
            throw new IllegalArgumentException("payload must not be null");
        }
        return MAPPER.valueToTree(payload);
    }

    /**
     * Reads a typed payload from an event. Throws when the payload does not match the contract,
     * which turns an incompatible event into a dead-letter record instead of a silent no-op.
     */
    public static <T> T readPayload(JsonNode payload, Class<T> type) {
        if (payload == null || payload.isNull()) {
            throw new IllegalArgumentException("payload must not be null");
        }
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        try {
            return MAPPER.treeToValue(payload, type);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                    "Payload does not match %s".formatted(type.getSimpleName()), exception);
        }
    }
}
