package com.deepcommerce.platform.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord> findByIdempotencyKey(String idempotencyKey);

    @Modifying
    @Query("DELETE FROM IdempotencyRecord r WHERE r.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);

    @Modifying
    @Query("UPDATE IdempotencyRecord r SET r.inFlight = false, r.responsePayload = :payload, r.responseStatus = :status, r.updatedAt = :now WHERE r.idempotencyKey = :key AND r.inFlight = true")
    int complete(@Param("key") String key, @Param("payload") String payload,
                 @Param("status") Integer status, @Param("now") Instant now);

    boolean existsByIdempotencyKey(String idempotencyKey);
}
