-- Explicit per-Maison OMS authorization matrix and immutable switch history.
-- Idempotent: safe to re-run in local H2 and shared MySQL environments.

CREATE TABLE IF NOT EXISTS oms_connector_authorizations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    connector_id VARCHAR(64) NOT NULL,
    authorized BOOLEAN NOT NULL DEFAULT TRUE,
    authorization_source VARCHAR(64) NOT NULL DEFAULT 'ADMIN',
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_oms_authorization_scope (tenant_id, maison_id, connector_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS oms_switch_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    from_connector_id VARCHAR(64),
    to_connector_id VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    operated_by VARCHAR(128),
    operated_at DATETIME(3) NOT NULL,
    trace_id VARCHAR(64),
    idempotent BOOLEAN NOT NULL DEFAULT FALSE,
    KEY idx_oms_switch_scope (tenant_id, maison_id, operated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
