package com.finflow.transaction.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    /**
     * Locks a batch of unpublished rows for this publisher and skips rows another instance already
     * locked, so adding a second publisher instance cannot double-publish.
     */
    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'PENDING'
            ORDER BY created_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEventEntity> lockPending(@Param("limit") int limit);

    /** Removes published rows older than {@code cutoff}; called by the retention job. */
    long deleteByStatusAndPublishedAtBefore(OutboxStatus status, Instant cutoff);

    /** Event history of one aggregate, oldest first. */
    List<OutboxEventEntity> findByAggregateIdOrderByCreatedAtAsc(UUID aggregateId);
}
