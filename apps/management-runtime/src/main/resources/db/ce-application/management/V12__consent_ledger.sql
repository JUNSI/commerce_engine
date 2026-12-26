-- C-07: unified customer consent ledger (grant/withdraw by tenant/channel/recipient/purpose).
CREATE TABLE IF NOT EXISTS consent_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64),
    maison_id VARCHAR(64),
    subject VARCHAR(128),
    channel VARCHAR(32) NOT NULL,
    recipient VARCHAR(256) NOT NULL,
    purpose VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL,
    policy_version VARCHAR(64),
    evidence VARCHAR(512),
    updated_by VARCHAR(128),
    effective_at DATETIME(3),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_consent_scope (tenant_id, subject, channel, recipient, purpose),
    KEY idx_consent_recipient (tenant_id, channel, recipient, purpose),
    KEY idx_consent_subject (tenant_id, subject)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
