package com.deepcommerce.apps.commerce.ownership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages order export job lifecycle.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommerceOrderExportJobs {

    public record JobSpec(
        String tenantId,
        String format,
        String dateFrom,
        String dateTo
    ) {}

    public record JobStatus(
        String jobId,
        String state, // PENDING, RUNNING, COMPLETED, FAILED
        String artifactUrl
    ) {}

    private final Map<String, JobStatus> jobs = new ConcurrentHashMap<>();

    public String submit(JobSpec spec) {
        String jobId = UUID.randomUUID().toString();
        jobs.put(jobId, new JobStatus(jobId, "PENDING", null));
        log.info("Submitted export job {} for tenant={}", jobId, spec.tenantId());
        return jobId;
    }

    public JobStatus status(String jobId) {
        return jobs.get(jobId);
    }
}
