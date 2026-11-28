package com.deepcommerce.scheduler.application.engine;

import com.deepcommerce.scheduler.application.handler.JobHandler;
import com.deepcommerce.scheduler.application.handler.JobHandlerRegistry;
import com.deepcommerce.scheduler.domain.entity.JobExecutionRecord;
import com.deepcommerce.scheduler.domain.entity.ScheduledJob;
import com.deepcommerce.scheduler.domain.repository.JobExecutionRecordRepository;
import com.deepcommerce.scheduler.domain.repository.ScheduledJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Core scheduler engine that scans for due jobs, locks them, and delegates to handlers.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SchedulerEngine {

    private final ScheduledJobRepository jobRepository;
    private final JobExecutionRecordRepository executionRepository;
    private final JobHandlerRegistry handlerRegistry;

    @Value("${scheduler.worker.id:${spring.application.name:scheduler}-0}")
    private String workerId;

    @Value("${scheduler.lock.ttl-minutes:5}")
    private int lockTtlMinutes;

    @Value("${scheduler.batch-size:50}")
    private int batchSize;

    @Value("${scheduler.worker.count:1}")
    private int workerCount;

    @Value("${scheduler.worker.index:0}")
    private int workerIndex;

    @Scheduled(fixedDelayString = "${scheduler.scan.interval-ms:10000}")
    @SchedulerLock(name = "schedulerScanAndExecute", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    @Transactional
    public void scanAndExecute() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expire = now.minusMinutes(lockTtlMinutes);

        // R3-1106: misfire handling — pick up jobs that missed their scheduled time
        List<ScheduledJob> misfired = jobRepository.findMisfiredJobs(now.minusMinutes(1), expire);
        for (ScheduledJob job : misfired) {
            if (!shouldHandle(job)) continue;
            int locked = jobRepository.tryLock(job.getId(), workerId, now, expire);
            if (locked == 0) continue;
            executeJob(job, null);
            log.info("[Scheduler] Misfire recovered for job {} (worker={})", job.getId(), workerId);
        }

        List<ScheduledJob> dueJobs = jobRepository.findDueJobs(now, expire);
        if (dueJobs.isEmpty()) {
            return;
        }
        int executed = 0;
        for (ScheduledJob job : dueJobs) {
            if (executed >= batchSize) break;
            if (!shouldHandle(job)) continue;
            int locked = jobRepository.tryLock(job.getId(), workerId, now, expire);
            if (locked == 0) continue;
            executeJob(job, null); // null triggeredBy = scheduler auto-run
            executed++;
        }
        if (executed > 0) {
            log.info("[Scheduler] Auto-executed {} scheduled jobs (worker={}/{}", executed, workerIndex, workerCount);
        }
    }

    /** R3-1106: worker sharding — only handle jobs where job.id % workerCount == workerIndex */
    private boolean shouldHandle(ScheduledJob job) {
        if (workerCount <= 1) return true;
        return Math.abs(job.getId().hashCode()) % workerCount == workerIndex;
    }

    /**
     * Manual trigger with audit trail.
     * @return execution record id
     */
    @Transactional
    public Long triggerManually(Long jobId, String triggeredBy) {
        ScheduledJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));
        if ("CANCELLED".equals(job.getStatus())) {
            throw new IllegalStateException("Cannot trigger cancelled job: " + jobId);
        }
        return executeJob(job, triggeredBy);
    }

    private Long executeJob(ScheduledJob job, String triggeredBy) {
        LocalDateTime now = LocalDateTime.now();
        LocalDate bizDate = LocalDate.now();

        // Create execution record
        JobExecutionRecord record = new JobExecutionRecord();
        record.setBizDate(bizDate);
        record.setJobId(job.getId());
        record.setJobName(job.getJobName());
        record.setJobType(job.getJobType());
        record.setStatus("RUNNING");
        record.setStartedAt(now);
        record.setWorkerId(workerId);
        record.setTriggeredBy(triggeredBy);
        record.setMaxRetries(job.getMaxRetries() != null ? job.getMaxRetries() : 3);
        record = executionRepository.save(record);

        int processed = 0;
        int failed = 0;
        String finalStatus;
        String finalMsg;

        try {
            JobHandler handler = handlerRegistry.get(job.getJobType())
                    .orElse(handlerRegistry.get("*")
                            .orElseThrow(() -> new IllegalStateException("No handler for job type: " + job.getJobType())));
            JobHandler.Result result = handler.handle(job);
            processed = result != null ? result.processedCount() : 0;
            failed = result != null ? result.failedCount() : 0;

            if (job.getCronExpression() != null && !job.getCronExpression().isBlank()) {
                LocalDateTime nextRun = computeNextRun(job.getCronExpression(), now);
                jobRepository.scheduleNext(job.getId(), nextRun);
            } else {
                jobRepository.markDone(job.getId(), "COMPLETED", "OK", now);
            }
            finalStatus = "COMPLETED";
            finalMsg = String.format("OK (processed=%d, failed=%d)", processed, failed);
            log.info("[Scheduler] Job {} ({}) executed successfully by worker={} triggeredBy={}",
                    job.getId(), job.getJobName(), workerId, triggeredBy);
        } catch (Exception e) {
            String msg = e.getMessage();
            int retries = job.getRetryCount() != null ? job.getRetryCount() : 0;
            int maxRetries = job.getMaxRetries() != null ? job.getMaxRetries() : 3;
            if (retries >= maxRetries) {
                jobRepository.markDone(job.getId(), "FAILED", msg, now);
                finalStatus = "FAILED";
                finalMsg = msg;
                log.error("[Scheduler] Job {} ({}) failed permanently after {} retries: {}", job.getId(), job.getJobName(), retries, msg);
            } else {
                LocalDateTime nextRetry = now.plusMinutes(5L * (retries + 1));
                jobRepository.scheduleNext(job.getId(), nextRetry);
                finalStatus = "FAILED";
                finalMsg = String.format("Retry %d/%d: %s", retries + 1, maxRetries, msg);
                log.warn("[Scheduler] Job {} ({}) failed (retry {}/{}), next retry at {}: {}",
                        job.getId(), job.getJobName(), retries + 1, maxRetries, nextRetry, msg);
            }
        }

        executionRepository.markDone(record.getId(), finalStatus, finalMsg, LocalDateTime.now(), processed, failed);
        return record.getId();
    }

    private LocalDateTime computeNextRun(String cron, LocalDateTime base) {
        try {
            org.springframework.scheduling.support.CronExpression expr = org.springframework.scheduling.support.CronExpression.parse(cron);
            java.time.ZonedDateTime next = expr.next(base.atZone(java.time.ZoneId.systemDefault()));
            return next != null ? next.toLocalDateTime() : base.plusHours(1);
        } catch (Exception e) {
            log.warn("Invalid cron expression '{}', defaulting to +1h", cron);
            return base.plusHours(1);
        }
    }
}
