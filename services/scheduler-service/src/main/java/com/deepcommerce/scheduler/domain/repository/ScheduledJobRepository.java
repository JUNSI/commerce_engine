package com.deepcommerce.scheduler.domain.repository;

import com.deepcommerce.scheduler.domain.entity.ScheduledJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ScheduledJobRepository extends JpaRepository<ScheduledJob, Long> {

    Optional<ScheduledJob> findByJobName(String jobName);

    @Query("SELECT j FROM ScheduledJob j WHERE j.status = 'PENDING' AND j.nextRunAt <= :now AND (j.lockedBy IS NULL OR j.lockedAt < :expire) ORDER BY j.nextRunAt ASC")
    List<ScheduledJob> findDueJobs(@Param("now") LocalDateTime now, @Param("expire") LocalDateTime expire);

    @Query("SELECT j FROM ScheduledJob j WHERE j.status IN ('PENDING','RUNNING') AND j.nextRunAt < :misfireThreshold AND (j.lockedBy IS NULL OR j.lockedAt < :expire) ORDER BY j.nextRunAt ASC")
    List<ScheduledJob> findMisfiredJobs(@Param("misfireThreshold") LocalDateTime misfireThreshold, @Param("expire") LocalDateTime expire);

    @Modifying
    @Query("UPDATE ScheduledJob j SET j.lockedBy = :workerId, j.lockedAt = :now WHERE j.id = :id AND (j.lockedBy IS NULL OR j.lockedAt < :expire)")
    int tryLock(@Param("id") Long id, @Param("workerId") String workerId, @Param("now") LocalDateTime now, @Param("expire") LocalDateTime expire);

    @Modifying
    @Query("UPDATE ScheduledJob j SET j.status = :status, j.resultMessage = :msg, j.lastRunAt = :now, j.retryCount = j.retryCount + 1, j.lockedBy = NULL, j.lockedAt = NULL WHERE j.id = :id")
    int markDone(@Param("id") Long id, @Param("status") String status, @Param("msg") String msg, @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE ScheduledJob j SET j.nextRunAt = :nextRunAt, j.status = 'PENDING' WHERE j.id = :id")
    int scheduleNext(@Param("id") Long id, @Param("nextRunAt") LocalDateTime nextRunAt);
}
