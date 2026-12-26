-- Align shared platform tables with the current platform entity contract.
ALTER TABLE outbox_events ADD COLUMN event_id VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN tenant_id VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN source_service VARCHAR(128);
ALTER TABLE outbox_events ADD COLUMN event_version VARCHAR(16) DEFAULT '1.0';
ALTER TABLE outbox_events ADD COLUMN aggregate_version BIGINT;
ALTER TABLE outbox_events ADD COLUMN trace_id VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN release_id VARCHAR(128);
ALTER TABLE outbox_events ADD COLUMN correlation_id VARCHAR(128);
ALTER TABLE outbox_events ADD COLUMN channel VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN store_code VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN biz_key VARCHAR(256);
ALTER TABLE outbox_events ADD COLUMN lease_token VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN lease_until TIMESTAMP NULL;

ALTER TABLE consumed_events ADD COLUMN tenant_id VARCHAR(64);
ALTER TABLE consumed_events ADD COLUMN event_fingerprint VARCHAR(64);
ALTER TABLE consumed_events ADD COLUMN aggregate_source VARCHAR(128);
ALTER TABLE consumed_events ADD COLUMN aggregate_id VARCHAR(128);
ALTER TABLE consumed_events ADD COLUMN aggregate_version BIGINT;
ALTER TABLE consumed_events ADD COLUMN processing_token VARCHAR(64);
ALTER TABLE consumed_events ADD COLUMN outcome VARCHAR(16) DEFAULT 'PENDING';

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
    UNIQUE KEY uq_inbox_aggregate_version (tenant_id, consumer_name, aggregate_source, aggregate_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS shedlock (
    name VARCHAR(64) NOT NULL,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at TIMESTAMP(3) NOT NULL,
    locked_by VARCHAR(255) NOT NULL,
    PRIMARY KEY (name)
);
