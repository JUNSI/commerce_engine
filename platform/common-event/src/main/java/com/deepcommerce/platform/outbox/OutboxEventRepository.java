package com.deepcommerce.platform.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    List<OutboxEvent> findTop100ByProcessedAtIsNullOrderByCreatedAtAsc();

    @Modifying
    @Query("UPDATE OutboxEvent e SET e.processedAt = ?2 WHERE e.id = ?1")
    int markProcessed(Long id, Instant processedAt);

    @Modifying
    @Query("DELETE FROM OutboxEvent e WHERE e.processedAt IS NOT NULL AND e.processedAt < ?1")
    int deleteProcessedBefore(Instant cutoff);

    @Query(value = "SELECT * FROM outbox_events WHERE processed_at IS NULL AND (lease_until IS NULL OR lease_until < NOW()) ORDER BY created_at ASC LIMIT 100 FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<OutboxEvent> lockNextClaimable();

    @Modifying
    @Query(value = "UPDATE outbox_events SET lease_token = ?2, lease_until = FROM_UNIXTIME(?3 / 1000000) WHERE id = ?1 AND (lease_token IS NULL OR lease_until < NOW())", nativeQuery = true)
    int claim(Long id, String token, long leaseUntilMicros);

    @Modifying
    @Query(value = "UPDATE outbox_events SET lease_token = NULL, lease_until = NULL WHERE id = ?1 AND lease_token = ?2", nativeQuery = true)
    int completeClaim(Long id, String token);
}
