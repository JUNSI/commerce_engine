-- Platform outbox/inbox schema for payment runtime (complete shape for JPA entities).

CREATE TABLE IF NOT EXISTS outbox_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64),
    tenant_id VARCHAR(64),
    source_service VARCHAR(128),
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload TEXT NOT NULL,
    destination VARCHAR(128),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    processed_at DATETIME(3),
    event_version VARCHAR(16) DEFAULT '1.0',
    aggregate_version BIGINT,
    trace_id VARCHAR(64),
    release_id VARCHAR(128),
    correlation_id VARCHAR(128),
    channel VARCHAR(64),
    store_code VARCHAR(64),
    biz_key VARCHAR(256),
    lease_token VARCHAR(64),
    lease_until TIMESTAMP NULL,
    KEY idx_unprocessed (processed_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS consumed_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64),
    event_type VARCHAR(128) NOT NULL,
    handler_name VARCHAR(128) NOT NULL,
    event_fingerprint VARCHAR(64),
    aggregate_source VARCHAR(128),
    aggregate_id VARCHAR(128),
    aggregate_version BIGINT,
    processing_token VARCHAR(64),
    outcome VARCHAR(16) DEFAULT 'PENDING',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_consumed_event_handler (tenant_id, handler_name, event_id),
    KEY idx_event_id (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS dead_letter_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload TEXT,
    error_message VARCHAR(2048),
    stack_trace TEXT,
    retry_count INT DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    resolved_at DATETIME(3),
    KEY idx_dlq_unresolved (resolved_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS idempotency_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    idempotency_key VARCHAR(64) NOT NULL UNIQUE,
    business_key VARCHAR(256),
    request_fingerprint VARCHAR(512),
    response_payload TEXT,
    response_status INT,
    ttl_minutes INT NOT NULL DEFAULT 1440,
    in_flight BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3) NOT NULL,
    KEY idx_idem_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS inbox_aggregate_versions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    consumer_name VARCHAR(128) NOT NULL,
    aggregate_source VARCHAR(128) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    last_version BIGINT NOT NULL DEFAULT 0,
    last_event_id VARCHAR(64),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_inbox_aggregate_version (tenant_id, consumer_name, aggregate_source, aggregate_id),
    KEY idx_inbox_aggregate_consumer (tenant_id, consumer_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
