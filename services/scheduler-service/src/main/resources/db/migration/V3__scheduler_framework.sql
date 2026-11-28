-- B2-A Scheduler minimum framework (R2-1125)
-- Drop old empty table and create the full scheduled_jobs table
DROP TABLE IF EXISTS scheduler;

CREATE TABLE IF NOT EXISTS scheduled_jobs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    job_name VARCHAR(128) NOT NULL,
    job_type VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    cron_expression VARCHAR(64),
    next_run_at DATETIME(3),
    last_run_at DATETIME(3),
    payload VARCHAR(4000),
    retry_count INT DEFAULT 0,
    max_retries INT DEFAULT 3,
    result_message VARCHAR(2048),
    locked_by VARCHAR(64),
    locked_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_job_status_next (status, next_run_at),
    KEY idx_job_type (job_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
