-- Connector governance, environment instances and Maison/tenant binding tables.

CREATE TABLE IF NOT EXISTS connectors (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    type VARCHAR(32) NOT NULL,
    version VARCHAR(64),
    status VARCHAR(24) NOT NULL DEFAULT 'healthy',
    simulated BOOLEAN NOT NULL DEFAULT TRUE,
    owner VARCHAR(64) DEFAULT 'INTEGRATION',
    description VARCHAR(512),
    last_operation_action VARCHAR(64),
    last_operation_at DATETIME(3),
    last_operation_success BOOLEAN,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS connector_instances (
    id VARCHAR(96) PRIMARY KEY,
    connector_id VARCHAR(64) NOT NULL,
    environment VARCHAR(32) NOT NULL,
    endpoint VARCHAR(512),
    status VARCHAR(24) NOT NULL DEFAULT 'healthy',
    version VARCHAR(64),
    simulated BOOLEAN NOT NULL DEFAULT TRUE,
    last_operation_action VARCHAR(64),
    last_operation_at DATETIME(3),
    last_operation_success BOOLEAN,
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_connector_instance (connector_id, environment)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS maison_connector_bindings (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    connector_type VARCHAR(32) NOT NULL,
    connector_id VARCHAR(64) NOT NULL,
    instance_id VARCHAR(96),
    authorized BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_maison_connector_binding (tenant_id, maison_id, connector_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
