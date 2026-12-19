-- Workspace, capability grant, scoped configuration and membership tables for management runtime.

CREATE TABLE IF NOT EXISTS workspaces (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    type VARCHAR(16) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    brands_json TEXT,
    description VARCHAR(512),
    synthetic TINYINT(1) DEFAULT 1,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS workspace_memberships (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    workspace_id VARCHAR(64) NOT NULL,
    subject VARCHAR(128) NOT NULL,
    roles VARCHAR(512),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_membership_subject (subject, workspace_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS workspace_capability_grants (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    workspace_id VARCHAR(64) NOT NULL,
    brand_id VARCHAR(64),
    feature_key VARCHAR(64) NOT NULL,
    feature_name VARCHAR(128) NOT NULL,
    channel_type VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    reason VARCHAR(256),
    locked_reason VARCHAR(256),
    source VARCHAR(64),
    version INT NOT NULL DEFAULT 1,
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_cap_workspace (workspace_id, brand_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS config_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    scope_level VARCHAR(16) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    channel_type VARCHAR(24),
    channel_instance VARCHAR(64),
    boutique_code VARCHAR(64),
    config_key VARCHAR(128) NOT NULL,
    config_value VARCHAR(512) NOT NULL,
    locked TINYINT(1) NOT NULL DEFAULT 0,
    source VARCHAR(64),
    version INT NOT NULL DEFAULT 1,
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_config_scope (tenant_id, maison_id, config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
