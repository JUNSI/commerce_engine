-- B-10: notification template version governance + provider delivery receipt fields.
ALTER TABLE notification_records ADD COLUMN IF NOT EXISTS provider_status VARCHAR(32);
ALTER TABLE notification_records ADD COLUMN IF NOT EXISTS delivered_at DATETIME(3);
ALTER TABLE notification_records ADD COLUMN IF NOT EXISTS receipt_detail VARCHAR(512);

CREATE TABLE IF NOT EXISTS notification_templates (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    template_code VARCHAR(64) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    locale VARCHAR(16) NOT NULL,
    version_no INT NOT NULL,
    subject_template VARCHAR(512),
    content_template TEXT NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_by VARCHAR(128),
    approved_by VARCHAR(128),
    activated_by VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    approved_at DATETIME(3),
    activated_at DATETIME(3),
    retired_at DATETIME(3),
    UNIQUE KEY uk_notification_template_version (tenant_id, maison_id, template_code, channel, locale, version_no),
    KEY idx_notification_template_active (tenant_id, maison_id, template_code, channel, locale, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
