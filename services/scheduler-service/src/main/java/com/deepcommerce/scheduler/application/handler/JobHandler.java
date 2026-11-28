package com.deepcommerce.scheduler.application.handler;

import com.deepcommerce.scheduler.domain.entity.ScheduledJob;

/**
 * Handler interface for executing scheduled jobs.
 * Implementations are registered in {@link JobHandlerRegistry} by jobType.
 */
public interface JobHandler {

    /** The job type this handler supports (e.g. ORDER_TIMEOUT). */
    String jobType();

    /**
     * Execute the job. Throw exception to mark FAILED (will retry up to maxRetries).
     * @return execution result with processed/failed counts for batch jobs
     */
    Result handle(ScheduledJob job) throws Exception;

    /**
     * Execution result returned by handlers.
     * @param processedCount number of items successfully processed
     * @param failedCount number of items failed
     */
    record Result(int processedCount, int failedCount) {
        public static Result ok() { return new Result(0, 0); }
        public static Result of(int processed, int failed) { return new Result(processed, failed); }
    }
}
