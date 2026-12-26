-- P0-17 trusted signed policy snapshot cache and pinned quote policy facts.
CREATE TABLE IF NOT EXISTS runtime_policy_snapshots (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    release_no VARCHAR(64) NOT NULL,
    scope_key VARCHAR(256) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    status VARCHAR(24) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    content_json LONGTEXT NOT NULL,
    manifest_json LONGTEXT NOT NULL,
    manifest_signature VARCHAR(512) NOT NULL,
    activated_at DATETIME(3),
    expires_at DATETIME(3) NOT NULL,
    verified_at DATETIME(3) NOT NULL,
    source VARCHAR(32) NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE KEY uk_runtime_policy_release (release_no),
    KEY idx_runtime_policy_scope (scope_key, verified_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE quotes ADD COLUMN IF NOT EXISTS policy_manifest_json LONGTEXT;
ALTER TABLE quotes ADD COLUMN IF NOT EXISTS policy_manifest_signature VARCHAR(512);
ALTER TABLE quotes ADD COLUMN IF NOT EXISTS policy_expires_at DATETIME(3);
ALTER TABLE quotes ADD COLUMN IF NOT EXISTS policy_verified_at DATETIME(3);
ALTER TABLE quotes ADD COLUMN IF NOT EXISTS policy_source VARCHAR(32);
