-- P0-17/21/22: trusted policy snapshot cache and pinned payment intent bindings.
CREATE TABLE IF NOT EXISTS payment_policy_snapshots (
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
    UNIQUE KEY uk_payment_policy_release (release_no),
    KEY idx_payment_policy_scope (scope_key, verified_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE payment_intents ADD COLUMN IF NOT EXISTS policy_expires_at DATETIME(3);
ALTER TABLE payment_intents ADD COLUMN IF NOT EXISTS policy_verified_at DATETIME(3);
ALTER TABLE payment_intents ADD COLUMN IF NOT EXISTS policy_source VARCHAR(32);
ALTER TABLE payment_intents ADD COLUMN IF NOT EXISTS cart_no VARCHAR(64);
ALTER TABLE payment_intents ADD COLUMN IF NOT EXISTS checkout_cart_no VARCHAR(64);
