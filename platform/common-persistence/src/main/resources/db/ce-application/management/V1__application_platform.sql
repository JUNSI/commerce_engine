-- Platform-level tables for management runtime

CREATE TABLE IF NOT EXISTS policy_releases (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    release_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    content_hash VARCHAR(64) NOT NULL,
    content_json LONGTEXT NOT NULL,
    manifest_json LONGTEXT NOT NULL,
    manifest_signature VARCHAR(512) NOT NULL,
    parent_release_id BIGINT,
    created_by VARCHAR(128) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    approved_by VARCHAR(128),
    approved_at DATETIME(3),
    activated_at DATETIME(3),
    expires_at DATETIME(3),
    revoked_at DATETIME(3),
    UNIQUE KEY uk_policy_release_no (release_no),
    KEY idx_policy_release_scope (tenant_id, maison_id, status),
    KEY idx_policy_release_active (tenant_id, maison_id, activated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS policy_release_audit (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    release_no VARCHAR(64) NOT NULL,
    action VARCHAR(32) NOT NULL,
    actor VARCHAR(128) NOT NULL,
    comment VARCHAR(1024),
    content_hash VARCHAR(64),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_policy_release_audit (release_no, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ownership_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    aggregate_no VARCHAR(128),
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    external_owner_id VARCHAR(128),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_ownership_record (aggregate_type, aggregate_id),
    KEY idx_ownership_tenant (tenant_id, aggregate_type),
    KEY idx_ownership_no (aggregate_type, aggregate_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
