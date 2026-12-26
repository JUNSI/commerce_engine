-- R2.4 Notification capability embedded in management runtime.
-- Gated by ce.notification.enabled (default false); records start as PENDING only.

CREATE TABLE IF NOT EXISTS notification_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    notification_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64),
    maison_id VARCHAR(64),
    channel VARCHAR(32) NOT NULL,
    recipient VARCHAR(256) NOT NULL,
    subject VARCHAR(256),
    content TEXT,
    reference_no VARCHAR(64),
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    failure_reason VARCHAR(512),
    provider_reference VARCHAR(128),
    created_by VARCHAR(128),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3),
    UNIQUE KEY uk_notification_no (notification_no),
    KEY idx_notification_tenant (tenant_id, created_at),
    KEY idx_notification_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
