package com.finflow.notification.repository;

import com.finflow.notification.entity.NotificationEntity;
import com.finflow.notification.entity.NotificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository
        extends JpaRepository<NotificationEntity, UUID>, JpaSpecificationExecutor<NotificationEntity> {

    Optional<NotificationEntity> findByEventId(UUID eventId);

    /**
     * Rows the retry job may deliver: a failed delivery under the attempt budget, or a pending row old enough
     * that the consumer's own delivery attempt would already have finished (covers a crash between commit and
     * delivery).
     */
    @Query("""
            SELECT n FROM NotificationEntity n
            WHERE n.attempts < :maxAttempts
              AND (n.status = :failed OR (n.status = :pending AND n.createdAt < :staleBefore))
            ORDER BY n.createdAt
            """)
    List<NotificationEntity> findRetryable(@Param("maxAttempts") int maxAttempts,
                                           @Param("failed") NotificationStatus failed,
                                           @Param("pending") NotificationStatus pending,
                                           @Param("staleBefore") Instant staleBefore);
}
