-- B-09: customization preview/confirmation/attachment metadata and compensation records.
CREATE TABLE IF NOT EXISTS commerce_customization_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    order_no VARCHAR(64),
    sku VARCHAR(64) NOT NULL,
    customization_json TEXT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    attachments_json TEXT,
    options_json TEXT,
    total_price DECIMAL(18,2),
    currency VARCHAR(8),
    lead_time_days INT,
    status VARCHAR(32) NOT NULL,
    failure_reason VARCHAR(512),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3),
    UNIQUE KEY uk_customization_request_no (request_no),
    KEY idx_customization_tenant_status (tenant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
