-- Durable sync checkpoints for OCP/BTQ master-data and Marketplace read-only order sync.
-- Idempotent migration for local H2 and shared MySQL.

CREATE TABLE IF NOT EXISTS integration_sync_checkpoints (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    sync_key VARCHAR(64) NOT NULL,
    cursor VARCHAR(512),
    last_status VARCHAR(32) NOT NULL DEFAULT 'IDLE',
    last_error VARCHAR(512),
    items_synced BIGINT DEFAULT 0,
    stale_before VARCHAR(64),
    last_synced_at DATETIME(3),
    updated_at DATETIME(3),
    UNIQUE KEY uk_sync_checkpoint_scope (tenant_id, maison_id, sync_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
