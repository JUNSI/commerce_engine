-- Gap closure: fapiao lifecycle, carrier tracking callbacks, CRM projection, sync conflicts and marketplace mirror.
CREATE TABLE IF NOT EXISTS integration_fapiao_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    order_no VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    title VARCHAR(256),
    tax_no_masked VARCHAR(64),
    amount DECIMAL(18,2),
    currency VARCHAR(8),
    provider VARCHAR(64),
    provider_fapiao_no VARCHAR(128),
    provider_reference VARCHAR(128),
    original_fapiao_no VARCHAR(128),
    content_hash VARCHAR(64),
    idempotency_key VARCHAR(160),
    last_error VARCHAR(512),
    download_count INT DEFAULT 0,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3),
    issued_at DATETIME(3),
    red_flushed_at DATETIME(3),
    UNIQUE KEY uk_fapiao_request_no (request_no),
    KEY idx_fapiao_tenant_order (tenant_id, order_no),
    KEY idx_fapiao_status (tenant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS integration_carrier_tracking_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    provider VARCHAR(64) NOT NULL,
    event_id VARCHAR(128) NOT NULL,
    tracking_no VARCHAR(128) NOT NULL,
    order_no VARCHAR(64),
    return_no VARCHAR(64),
    status VARCHAR(64) NOT NULL,
    anomaly BOOLEAN DEFAULT FALSE,
    anomaly_reason VARCHAR(512),
    payload_hash VARCHAR(64),
    received_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    occurred_at DATETIME(3),
    UNIQUE KEY uk_carrier_event (tenant_id, provider, event_id),
    KEY idx_carrier_tracking (tenant_id, tracking_no, received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS integration_customer_projections (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    customer_id VARCHAR(128) NOT NULL,
    crm_identity_id VARCHAR(128),
    display_name VARCHAR(256),
    tier VARCHAR(64),
    phone_masked VARCHAR(64),
    email_masked VARCHAR(256),
    consent_status VARCHAR(32),
    consent_json TEXT,
    source_system VARCHAR(64),
    entity_version VARCHAR(64),
    synced_at DATETIME(3),
    stale BOOLEAN DEFAULT FALSE,
    last_error VARCHAR(512),
    updated_at DATETIME(3),
    UNIQUE KEY uk_crm_projection (tenant_id, maison_id, customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS integration_sync_conflicts (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    domain VARCHAR(64) NOT NULL,
    source_id VARCHAR(128) NOT NULL,
    existing_version VARCHAR(64),
    incoming_version VARCHAR(64),
    resolution VARCHAR(64) NOT NULL,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_sync_conflict_scope (tenant_id, maison_id, domain)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS integration_marketplace_mirror_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    record_type VARCHAR(32) NOT NULL,
    external_id VARCHAR(128) NOT NULL,
    order_no VARCHAR(64),
    channel VARCHAR(64),
    status VARCHAR(64),
    entity_version VARCHAR(64),
    payload_json TEXT,
    stale BOOLEAN DEFAULT FALSE,
    last_error VARCHAR(512),
    synced_at DATETIME(3),
    updated_at DATETIME(3),
    UNIQUE KEY uk_marketplace_mirror (tenant_id, maison_id, record_type, external_id),
    KEY idx_marketplace_mirror_type (tenant_id, maison_id, record_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
