-- Shared adapter-library code has no database of its own. PSP audit rows belong
-- to Payment; this grants no access to the Integration application's audit data.
CREATE TABLE message_audits (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vendor VARCHAR(64) NOT NULL,
    direction VARCHAR(32) NOT NULL,
    biz_key VARCHAR(64) NOT NULL,
    operation VARCHAR(32),
    payload LONGTEXT NOT NULL,
    response_payload LONGTEXT,
    status VARCHAR(16),
    error_message VARCHAR(512),
    created_at DATETIME(6) NOT NULL,
    KEY idx_audit_vendor (vendor),
    KEY idx_audit_biz_key (biz_key),
    KEY idx_audit_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
