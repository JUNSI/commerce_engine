-- Commerce physical model compatibility only; no seeded jobs, external actions or legacy adoption.
CREATE TABLE `import-exports` (
    failed_records INTEGER NOT NULL,
    success_records INTEGER NOT NULL,
    total_records INTEGER,
    completed_at DATETIME(6),
    created_at DATETIME(6),
    file_format VARCHAR(8) NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    scheduled_at DATETIME(6),
    started_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    job_type VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    entity_type VARCHAR(32) NOT NULL,
    job_no VARCHAR(32) NOT NULL,
    tenant_id VARCHAR(32),
    created_by VARCHAR(64),
    job_name VARCHAR(128) NOT NULL,
    file_name VARCHAR(256),
    file_url VARCHAR(512),
    error_log TEXT,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE `import-exports` ADD CONSTRAINT uk_import_exports_job_no UNIQUE (job_no);
