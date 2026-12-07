package com.finflow.transaction.event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEventEntity, UUID> {

    /**
     * Inserts the dedupe marker if it is absent. {@code ON CONFLICT DO NOTHING} makes a concurrent
     * duplicate delivery harmless instead of failing the consumer's transaction.
     */
    @Modifying
    @Query(value = """
            INSERT INTO processed_events (event_id, consumer_group, event_type, processed_at)
            VALUES (:eventId, :consumerGroup, :eventType, :processedAt)
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("eventId") UUID eventId,
                       @Param("consumerGroup") String consumerGroup,
                       @Param("eventType") String eventType,
                       @Param("processedAt") Instant processedAt);
}
