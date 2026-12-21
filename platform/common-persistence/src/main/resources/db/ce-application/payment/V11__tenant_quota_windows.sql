CREATE TABLE IF NOT EXISTS tenant_quota_windows (
    tenant_id VARCHAR(64) NOT NULL,
    window_minute BIGINT NOT NULL,
    request_count BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, window_minute)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
