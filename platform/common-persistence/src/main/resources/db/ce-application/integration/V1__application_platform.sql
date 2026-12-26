-- Platform-level tables for integration runtime

CREATE TABLE IF NOT EXISTS ce_integration_outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id VARCHAR(64),
    tenant_id VARCHAR(64),
    source_service VARCHAR(128),
    aggregate_type VARCHAR(255) NOT NULL,
    aggregate_id VARCHAR(255) NOT NULL,
    event_type VARCHAR(255) NOT NULL,
    payload TEXT NOT NULL,
    destination VARCHAR(128),
    trace_id VARCHAR(255),
    release_id VARCHAR(128),
    correlation_id VARCHAR(128),
    channel VARCHAR(64),
    store_code VARCHAR(64),
    biz_key VARCHAR(256),
    event_version VARCHAR(16) DEFAULT '1.0',
    aggregate_version BIGINT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMP NULL,
    lease_token VARCHAR(64),
    lease_until TIMESTAMP NULL,
    INDEX idx_integration_outbox_unprocessed (processed_at, created_at)
);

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

CREATE TABLE IF NOT EXISTS integration_callbacks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    vendor VARCHAR(64) NOT NULL,
    biz_key VARCHAR(256) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    received_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_integration_callback (tenant_id, vendor, biz_key, payload_hash),
    KEY idx_integration_callback_received (received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
