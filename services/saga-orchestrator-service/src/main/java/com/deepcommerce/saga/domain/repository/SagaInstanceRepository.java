package com.deepcommerce.saga.domain.repository;

import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface SagaInstanceRepository extends JpaRepository<SagaInstance, Long> {
    Optional<SagaInstance> findBySagaKey(String sagaKey);

    /**
     * Optimistic locking: acquire lock only if unlocked OR lock has expired.
     */
    @Modifying
    @Query("UPDATE SagaInstance s SET s.lockedBy = :lockedBy, s.lockedAt = :lockedAt, s.lockExpiresAt = :lockExpiresAt " +
           "WHERE s.id = :id AND (s.lockedBy IS NULL OR s.lockExpiresAt < :now)")
    int tryLock(@Param("id") Long id, @Param("lockedBy") String lockedBy,
                @Param("lockedAt") LocalDateTime lockedAt, @Param("lockExpiresAt") LocalDateTime lockExpiresAt,
                @Param("now") LocalDateTime now);

    /**
     * Heartbeat: extend lock expiry for owned instances.
     */
    @Modifying
    @Query("UPDATE SagaInstance s SET s.lockExpiresAt = :newExpiresAt " +
           "WHERE s.id = :id AND s.lockedBy = :lockedBy AND s.status = :status")
    int renewLock(@Param("id") Long id, @Param("lockedBy") String lockedBy,
                  @Param("newExpiresAt") LocalDateTime newExpiresAt, @Param("status") String status);

    /**
     * Release lock.
     */
    @Modifying
    @Query("UPDATE SagaInstance s SET s.lockedBy = NULL, s.lockedAt = NULL, s.lockExpiresAt = NULL " +
           "WHERE s.id = :id AND s.lockedBy = :lockedBy")
    int unlock(@Param("id") Long id, @Param("lockedBy") String lockedBy);

    /**
     * Find all in-progress instances locked by a given worker (for heartbeat batch renew).
     */
    @Query("SELECT s FROM SagaInstance s WHERE s.lockedBy = :lockedBy AND s.status = :status")
    List<SagaInstance> findLockedBy(@Param("lockedBy") String lockedBy, @Param("status") String status);

    /**
     * Find stale in-progress instances whose lock has expired (for recovery).
     */
    @Query("SELECT s FROM SagaInstance s WHERE s.status = :status AND s.lockExpiresAt < :now")
    List<SagaInstance> findStaleLocks(@Param("status") String status, @Param("now") LocalDateTime now);

    long countBySagaTypeAndStatusIn(String sagaType, java.util.Collection<String> statuses);
}
