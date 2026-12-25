-- Notification provider transport metadata + consent preferences (idempotent).
ALTER TABLE notification_records ADD COLUMN IF NOT EXISTS template_code VARCHAR(64);
ALTER TABLE notification_records ADD COLUMN IF NOT EXISTS attempts INT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS notification_preferences (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64),
    channel VARCHAR(32) NOT NULL,
    recipient VARCHAR(256) NOT NULL,
    opted_in BOOLEAN NOT NULL DEFAULT TRUE,
    reason VARCHAR(256),
    updated_by VARCHAR(128),
    updated_at DATETIME(3),
    UNIQUE KEY uk_notification_pref (tenant_id, channel, recipient)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
