-- R2.3 MyAccess staff sync: local staff identity + RBAC role mapping tables.
-- Gated by ce.identity.myaccess.enabled (default false); upserts keyed by external_id.

CREATE TABLE IF NOT EXISTS staff_identities (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    external_id VARCHAR(128) NOT NULL,
    username VARCHAR(128) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    source VARCHAR(32) NOT NULL DEFAULT 'MYACCESS',
    last_synced_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3),
    UNIQUE KEY uk_staff_external_id (external_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS staff_role_mappings (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    external_id VARCHAR(128) NOT NULL,
    role_key VARCHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_staff_role (external_id, role_key),
    KEY idx_staff_role_external (external_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
