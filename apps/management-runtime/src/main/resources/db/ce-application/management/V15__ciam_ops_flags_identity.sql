-- Gap closure: customer CIAM (OTP/sessions), consent propagation, notification ops, dynamic feature flags, channel/partner/device identity.
CREATE TABLE IF NOT EXISTS customer_otp_challenges (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    challenge_id VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    phone VARCHAR(512) NOT NULL,
    phone_hash VARCHAR(64) NOT NULL,
    customer_id VARCHAR(128),
    purpose VARCHAR(32) NOT NULL,
    code_hash VARCHAR(64) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 5,
    status VARCHAR(24) NOT NULL,
    step_up_token VARCHAR(128),
    step_up_expires_at DATETIME(3),
    expires_at DATETIME(3) NOT NULL,
    consumed_at DATETIME(3),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_otp_challenge (challenge_id),
    KEY idx_otp_phone_hash (tenant_id, phone_hash, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS customer_sessions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    session_id VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    customer_id VARCHAR(128) NOT NULL,
    channel VARCHAR(32),
    device_id VARCHAR(128),
    status VARCHAR(24) NOT NULL,
    issued_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3),
    revoked_at DATETIME(3),
    revoked_reason VARCHAR(256),
    UNIQUE KEY uk_customer_session (session_id),
    KEY idx_customer_session_customer (tenant_id, customer_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS consent_propagation_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    subject VARCHAR(128) NOT NULL,
    channel VARCHAR(32),
    recipient VARCHAR(256),
    purpose VARCHAR(32),
    consent_status VARCHAR(16) NOT NULL,
    target VARCHAR(32) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    detail VARCHAR(512),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_consent_prop_subject (tenant_id, subject, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS feature_flag_overrides (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    channel VARCHAR(64) NOT NULL,
    flag_key VARCHAR(128) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    kill_switch BOOLEAN NOT NULL DEFAULT FALSE,
    rollout_percentage INT NOT NULL DEFAULT 0,
    whitelist TEXT,
    version INT NOT NULL DEFAULT 1,
    updated_by VARCHAR(128),
    updated_at DATETIME(3),
    UNIQUE KEY uk_feature_override (tenant_id, maison_id, channel, flag_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS feature_flag_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    channel VARCHAR(64) NOT NULL,
    flag_key VARCHAR(128) NOT NULL,
    version_no INT NOT NULL,
    action VARCHAR(32) NOT NULL,
    snapshot_json TEXT,
    actor VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_feature_history (tenant_id, flag_key, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS channel_clients (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    client_id VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    channel VARCHAR(64) NOT NULL,
    partner_id VARCHAR(64),
    store_scope VARCHAR(512),
    scopes VARCHAR(512),
    status VARCHAR(24) NOT NULL,
    secret_hash VARCHAR(128) NOT NULL,
    quota_per_minute INT NOT NULL DEFAULT 600,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    revoked_at DATETIME(3),
    UNIQUE KEY uk_channel_client (client_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS device_bindings (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    device_id VARCHAR(128) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    store_code VARCHAR(64) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    certificate_fingerprint VARCHAR(256) NOT NULL,
    status VARCHAR(24) NOT NULL,
    bound_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    revoked_at DATETIME(3),
    UNIQUE KEY uk_device_binding (device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS partner_registrations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    partner_id VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    name VARCHAR(256) NOT NULL,
    scopes VARCHAR(512),
    status VARCHAR(24) NOT NULL,
    approved_by VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3),
    UNIQUE KEY uk_partner_registration (partner_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS channel VARCHAR(64);
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS store_code VARCHAR(64);
