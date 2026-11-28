package com.deepcommerce.scheduler.domain.repository;

import com.deepcommerce.scheduler.domain.entity.JobExecutionRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface JobExecutionRecordRepository extends JpaRepository<JobExecutionRecord, Long> {

    Optional<JobExecutionRecord> findByBizDateAndJobId(LocalDate bizDate, Long jobId);

    List<JobExecutionRecord> findByJobIdOrderByBizDateDesc(Long jobId);

    @Modifying
    @Query("UPDATE JobExecutionRecord r SET r.status = :status, r.completedAt = :now, r.resultMessage = :msg, " +
           "r.processedCount = :processed, r.failedCount = :failed WHERE r.id = :id")
    int markDone(@Param("id") Long id, @Param("status") String status, @Param("msg") String msg,
                 @Param("now") LocalDateTime now, @Param("processed") Integer processed,
                 @Param("failed") Integer failed);
}
