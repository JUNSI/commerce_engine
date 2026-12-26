-- Saga instance ownership tracking

CREATE TABLE IF NOT EXISTS saga_instance_ownership (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    saga_instance_id BIGINT NOT NULL,
    saga_key VARCHAR(128) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_sio_instance (saga_instance_id),
    INDEX idx_sio_tenant (tenant_id)
);
