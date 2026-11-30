-- Commerce physical model compatibility only; no seeded jobs, external actions or legacy adoption.
CREATE TABLE scheduled_jobs (
    max_retries INTEGER,
    retry_count INTEGER,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    last_run_at DATETIME(6),
    locked_at DATETIME(6),
    next_run_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    cron_expression VARCHAR(64),
    job_type VARCHAR(64) NOT NULL,
    locked_by VARCHAR(64),
    job_name VARCHAR(128) NOT NULL,
    result_message VARCHAR(2048),
    payload VARCHAR(4000),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_job_status_next ON scheduled_jobs (status, next_run_at);

CREATE INDEX idx_job_type ON scheduled_jobs (job_type);

CREATE TABLE job_execution_records (
    biz_date DATE NOT NULL,
    failed_count INTEGER,
    max_retries INTEGER,
    processed_count INTEGER,
    retry_count INTEGER,
    completed_at DATETIME(6),
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    job_id BIGINT NOT NULL,
    started_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    job_type VARCHAR(64) NOT NULL,
    triggered_by VARCHAR(64),
    worker_id VARCHAR(64),
    job_name VARCHAR(128) NOT NULL,
    result_message VARCHAR(2048),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_jer_job_id ON job_execution_records (job_id);

CREATE INDEX idx_jer_status ON job_execution_records (status);

CREATE INDEX idx_jer_started_at ON job_execution_records (started_at);

ALTER TABLE job_execution_records ADD CONSTRAINT uk_jer_bizdate_job UNIQUE (biz_date, job_id);

-- Required by the existing ShedLockConfig JDBC provider using database time.
CREATE TABLE shedlock (
    name VARCHAR(64) NOT NULL,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    locked_by VARCHAR(255) NOT NULL,
    PRIMARY KEY (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
