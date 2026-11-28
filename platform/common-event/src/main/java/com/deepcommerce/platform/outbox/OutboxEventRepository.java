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
}
