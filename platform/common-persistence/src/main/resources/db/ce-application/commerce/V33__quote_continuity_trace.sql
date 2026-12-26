-- Commerce runtime quote, continuity pending request and transaction trace tables.

CREATE TABLE IF NOT EXISTS price_book (
    sku VARCHAR(64) PRIMARY KEY,
    product_name VARCHAR(256) NOT NULL,
    currency VARCHAR(8) NOT NULL,
    unit_price DECIMAL(18,2) NOT NULL,
    source VARCHAR(64) NOT NULL,
    active TINYINT(1) NOT NULL DEFAULT 1,
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS quotes (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    quote_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    channel VARCHAR(32),
    channel_instance VARCHAR(64),
    store_code VARCHAR(64),
    boutique_code VARCHAR(64),
    customer_id VARCHAR(64),
    customer_tier VARCHAR(32),
    currency VARCHAR(8) NOT NULL,
    total_amount DECIMAL(18,2) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    source VARCHAR(64),
    expires_at DATETIME(3) NOT NULL,
    snapshot_json LONGTEXT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    policy_release_id VARCHAR(64),
    policy_version VARCHAR(128),
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_quote_no (quote_no),
    KEY idx_quote_tenant (tenant_id, maison_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS quote_lines (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    quote_id BIGINT NOT NULL,
    line_id VARCHAR(64) NOT NULL,
    sku VARCHAR(64) NOT NULL,
    product_name VARCHAR(256),
    quantity INT NOT NULL,
    unit_price DECIMAL(18,2) NOT NULL,
    line_total DECIMAL(18,2) NOT NULL,
    currency VARCHAR(8) NOT NULL,
    price_source VARCHAR(64),
    KEY idx_quote_lines_quote (quote_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS order_quote_links (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    order_id BIGINT,
    order_no VARCHAR(64) NOT NULL,
    quote_no VARCHAR(64) NOT NULL,
    command_id VARCHAR(64),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_order_quote_quote (tenant_id, quote_no),
    KEY idx_order_quote_order (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS continuity_pending_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    quote_no VARCHAR(64),
    order_no VARCHAR(64),
    failure_type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    decision_json LONGTEXT,
    input_json LONGTEXT,
    allowed_actions VARCHAR(512),
    idempotency_key VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_pending_request_no (request_no),
    UNIQUE KEY uk_pending_idem (tenant_id, idempotency_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS transaction_trace_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_key VARCHAR(64) NOT NULL,
    trace_id VARCHAR(64),
    tenant_id VARCHAR(64) NOT NULL,
    reference_id VARCHAR(128) NOT NULL,
    source VARCHAR(64) NOT NULL,
    stage VARCHAR(64) NOT NULL,
    stage_key VARCHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    message VARCHAR(512),
    details_json TEXT,
    occurred_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_trace_reference (tenant_id, reference_id, occurred_at),
    KEY idx_trace_id (tenant_id, trace_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
