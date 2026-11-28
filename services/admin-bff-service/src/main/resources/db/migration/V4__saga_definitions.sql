-- Saga Definition Management for Visual Designer
CREATE TABLE IF NOT EXISTS saga_definitions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    saga_type VARCHAR(64) NOT NULL UNIQUE,
    saga_name VARCHAR(128) NOT NULL,
    yaml_content TEXT NOT NULL,
    trigger_events VARCHAR(256),
    key_field VARCHAR(64) DEFAULT 'orderId',
    description VARCHAR(512),
    version INT NOT NULL DEFAULT 1,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by VARCHAR(64),
    updated_by VARCHAR(64),
    KEY idx_saga_type (saga_type),
    KEY idx_saga_active (active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
