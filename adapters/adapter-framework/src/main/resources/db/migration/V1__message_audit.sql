CREATE TABLE IF NOT EXISTS message_audits (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vendor VARCHAR(64) NOT NULL,
    direction VARCHAR(32) NOT NULL,
    biz_key VARCHAR(64) NOT NULL,
    operation VARCHAR(32),
    payload LONGTEXT NOT NULL,
    response_payload LONGTEXT,
    status VARCHAR(16),
    error_message VARCHAR(512),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_audit_vendor (vendor),
    INDEX idx_audit_biz_key (biz_key),
    INDEX idx_audit_created (created_at)
);
