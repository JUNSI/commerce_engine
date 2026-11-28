package com.deepcommerce.scheduler.application.service;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.scheduler.application.engine.SchedulerEngine;
import com.deepcommerce.scheduler.domain.entity.JobExecutionRecord;
import com.deepcommerce.scheduler.domain.entity.ScheduledJob;
import com.deepcommerce.scheduler.domain.repository.JobExecutionRecordRepository;
import com.deepcommerce.scheduler.domain.repository.ScheduledJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScheduledJobService {
    private final ScheduledJobRepository repository;
    private final JobExecutionRecordRepository executionRepository;
    private final SchedulerEngine schedulerEngine;

    public ScheduledJob findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Scheduled job not found: " + id));
    }

    public List<ScheduledJob> listByStatus(String status) {
        // Simplified list; production would use Pageable
        return repository.findAll().stream()
                .filter(j -> status == null || status.equals(j.getStatus()))
                .toList();
    }

    @Transactional
    public ScheduledJob create(String jobName, String jobType, String cronExpression,
                                LocalDateTime nextRunAt, String payload, Integer maxRetries) {
        ScheduledJob entity = new ScheduledJob();
        entity.setJobName(jobName);
        entity.setJobType(jobType);
        entity.setCronExpression(cronExpression);
        entity.setNextRunAt(nextRunAt != null ? nextRunAt : LocalDateTime.now());
        entity.setPayload(payload);
        entity.setMaxRetries(maxRetries != null ? maxRetries : 3);
        entity.setStatus("PENDING");
        return repository.save(entity);
    }

    @Transactional
    public ScheduledJob cancel(Long id) {
        ScheduledJob job = findById(id);
        job.setStatus("CANCELLED");
        job.setLockedBy(null);
        job.setLockedAt(null);
        return repository.save(job);
    }

    @Transactional
    public void delete(Long id) {
        repository.deleteById(id);
    }

    @Transactional
    public Long triggerManually(Long jobId, String triggeredBy) {
        log.info("[Scheduler] Manual trigger requested: jobId={} by={}", jobId, triggeredBy);
        return schedulerEngine.triggerManually(jobId, triggeredBy);
    }

    public List<JobExecutionRecord> listExecutions(Long jobId) {
        return executionRepository.findByJobIdOrderByBizDateDesc(jobId);
    }
}
