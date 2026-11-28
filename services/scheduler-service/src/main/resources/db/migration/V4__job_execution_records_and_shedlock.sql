-- R2-1125 Scheduler minimum framework enhancement
-- Execution records + ShedLock table

CREATE TABLE IF NOT EXISTS job_execution_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    biz_date DATE NOT NULL,
    job_id BIGINT NOT NULL,
    job_name VARCHAR(128) NOT NULL,
    job_type VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    started_at DATETIME(3),
    completed_at DATETIME(3),
    worker_id VARCHAR(64),
    triggered_by VARCHAR(64) COMMENT 'null=scheduler auto; userId=manual trigger',
    result_message VARCHAR(2048),
    retry_count INT DEFAULT 0,
    max_retries INT DEFAULT 3,
    processed_count INT DEFAULT 0 COMMENT 'batch job: items processed',
    failed_count INT DEFAULT 0 COMMENT 'batch job: items failed',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_jer_bizdate_job (biz_date, job_id),
    KEY idx_jer_job_id (job_id),
    KEY idx_jer_status (status),
    KEY idx_jer_started_at (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Scheduler job execution audit trail';

-- ShedLock distributed lock table
CREATE TABLE IF NOT EXISTS shedlock (
    name VARCHAR(64) NOT NULL,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    locked_by VARCHAR(255) NOT NULL,
    PRIMARY KEY (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
