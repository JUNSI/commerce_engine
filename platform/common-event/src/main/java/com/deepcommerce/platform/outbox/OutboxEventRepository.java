package com.deepcommerce.platform.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    <S extends OutboxEvent> S save(S event);

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    <S extends OutboxEvent> S saveAndFlush(S event);

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    <S extends OutboxEvent> List<S> saveAll(Iterable<S> events);

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    <S extends OutboxEvent> List<S> saveAllAndFlush(Iterable<S> events);

    // A short transaction holds this row lock only until the lease is durably committed.
    @Query(value = "SELECT * FROM outbox_events WHERE processed_at IS NULL "
            + "AND event_id IS NOT NULL AND tenant_id IS NOT NULL AND source_service IS NOT NULL "
            + "AND aggregate_version >= 0 AND trace_id IS NOT NULL AND release_id IS NOT NULL "
            + "AND TRIM(event_id) <> '' AND TRIM(tenant_id) <> '' AND TRIM(source_service) <> '' "
            + "AND TRIM(trace_id) <> '' AND TRIM(release_id) <> '' AND TRIM(event_version) <> '' "
            + "AND (lease_until IS NULL OR lease_until <= UTC_TIMESTAMP(3)) "
            + "ORDER BY created_at,id LIMIT 1 FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<OutboxEvent> lockNextClaimable();

    @Modifying
    @Query(value = "UPDATE outbox_events SET lease_token=?2, "
            + "lease_until=TIMESTAMPADD(MICROSECOND,?3,UTC_TIMESTAMP(3)) WHERE id=?1 AND processed_at IS NULL",
            nativeQuery = true)
    int claim(Long id, String token, long leaseMicroseconds);

    @Modifying
    @Query(value = "UPDATE outbox_events SET processed_at=UTC_TIMESTAMP(3),lease_token=NULL,lease_until=NULL "
            + "WHERE id=?1 AND CAST(lease_token AS BINARY)=CAST(?2 AS BINARY) AND processed_at IS NULL AND lease_until > UTC_TIMESTAMP(3)",
            nativeQuery = true)
    int completeClaim(Long id, String token);

    @Modifying
    @Query("DELETE FROM OutboxEvent e WHERE e.processedAt IS NOT NULL AND e.processedAt < ?1")
    int deleteProcessedBefore(Instant cutoff);
}
