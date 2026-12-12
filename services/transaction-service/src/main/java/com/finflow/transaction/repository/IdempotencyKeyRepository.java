package com.finflow.transaction.repository;

import com.finflow.transaction.entity.IdempotencyKeyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKeyEntity, UUID> {

    /** The key regardless of expiry; a request resolves the transaction and then decides by expiry. */
    Optional<IdempotencyKeyEntity> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    /** Removes expired locks. The referenced transaction is never deleted. */
    long deleteByExpiresAtBefore(Instant now);

    /** Removes one expired lock so its key can be reused. No-op if it is still active. */
    long deleteByCustomerIdAndIdempotencyKeyAndExpiresAtLessThanEqual(UUID customerId,
                                                                     String idempotencyKey,
                                                                     Instant now);
}
