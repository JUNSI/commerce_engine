-- Durable inbound callback dedupe/replay receipts (OMS and future external callbacks).
CREATE TABLE IF NOT EXISTS integration_callback_receipts (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    provider VARCHAR(32) NOT NULL,
    event_id VARCHAR(128) NOT NULL,
    order_no VARCHAR(64),
    external_status VARCHAR(64),
    payload_hash VARCHAR(64) NOT NULL,
    signature_valid BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(32) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    last_error VARCHAR(512),
    response_body TEXT,
    received_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    processed_at DATETIME(3),
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_integration_callback_event (tenant_id, provider, event_id),
    KEY idx_integration_callback_order (tenant_id, order_no),
    KEY idx_integration_callback_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
