-- Integration governance hardening (P0-P2):
-- 1. Connector instance configuration metadata (provider/mapping/auth references).
-- 2. Persisted live health probe history.
-- 3. Tenant/Maison scoped connector operation events (replaces global last_operation exposure).

ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS provider VARCHAR(64);
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS mapping_profile VARCHAR(64);
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS auth_mode VARCHAR(32) DEFAULT 'NONE';
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS credential_ref VARCHAR(256);
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS health_path VARCHAR(256) DEFAULT '/health';
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS timeout_ms INT;
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS config_source VARCHAR(32) DEFAULT 'LEGACY';
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS config_version VARCHAR(64);

CREATE TABLE IF NOT EXISTS connector_health_checks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    connector_id VARCHAR(64) NOT NULL,
    instance_id VARCHAR(96),
    environment VARCHAR(32),
    status VARCHAR(24) NOT NULL,
    source VARCHAR(32) NOT NULL,
    reason VARCHAR(256),
    detail VARCHAR(512),
    latency_ms INT,
    trace_id VARCHAR(64),
    checked_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_health_instance (connector_id, instance_id, checked_at),
    KEY idx_health_checked (checked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS connector_operation_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    connector_id VARCHAR(64) NOT NULL,
    connector_type VARCHAR(32),
    action VARCHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    availability_status VARCHAR(32),
    success BOOLEAN NOT NULL DEFAULT TRUE,
    message VARCHAR(512),
    related_connector_id VARCHAR(64),
    actor VARCHAR(128),
    trace_id VARCHAR(64),
    operated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_operation_scope (tenant_id, maison_id, operated_at),
    KEY idx_operation_connector (tenant_id, maison_id, connector_id, operated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
