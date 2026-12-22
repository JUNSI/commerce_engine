package com.deepcommerce.platform.outbox;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    List<OutboxEvent> findTop100ByProcessedAtIsNullOrderByCreatedAtAsc();

    long countByProcessedAtIsNull();

    @Query("SELECT MIN(e.createdAt) FROM OutboxEvent e WHERE e.processedAt IS NULL")
    Instant findOldestPendingCreatedAt();

    @Query("SELECT e FROM OutboxEvent e WHERE e.processedAt IS NULL "
        + "AND (e.leaseToken IS NULL OR e.leaseUntil IS NULL OR e.leaseUntil < :now) "
        + "ORDER BY e.createdAt ASC")
    List<OutboxEvent> findClaimable(@Param("now") Instant now, Pageable pageable);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE OutboxEvent e SET e.processedAt = :processedAt WHERE e.id = :id")
    int markProcessed(@Param("id") Long id, @Param("processedAt") Instant processedAt);

    @Modifying
    @Query("DELETE FROM OutboxEvent e WHERE e.processedAt IS NOT NULL AND e.processedAt < :cutoff")
    int deleteProcessedBefore(@Param("cutoff") Instant cutoff);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE OutboxEvent e SET e.leaseToken = :token, e.leaseUntil = :until "
        + "WHERE e.id = :id AND e.processedAt IS NULL "
        + "AND (e.leaseToken IS NULL OR e.leaseUntil IS NULL OR e.leaseUntil < :now)")
    int claim(@Param("id") Long id, @Param("token") String token,
              @Param("now") Instant now, @Param("until") Instant until);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE OutboxEvent e SET e.processedAt = :processedAt, e.leaseToken = NULL, e.leaseUntil = NULL "
        + "WHERE e.id = :id AND e.leaseToken = :token AND e.processedAt IS NULL")
    int completeClaim(@Param("id") Long id, @Param("token") String token,
                      @Param("processedAt") Instant processedAt);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE OutboxEvent e SET e.leaseToken = NULL, e.leaseUntil = NULL "
        + "WHERE e.id = :id AND e.leaseToken = :token")
    int releaseClaim(@Param("id") Long id, @Param("token") String token);
}
