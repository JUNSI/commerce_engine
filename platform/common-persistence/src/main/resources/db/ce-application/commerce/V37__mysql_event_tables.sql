-- MySQL 8 application chain. Combines the fd5d7d9c V1 event base and main V28/V29 fields.
-- Do not adopt service-owned tables. ApplicationMigrationComposer checks ownership first.
CREATE TABLE IF NOT EXISTS consumed_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    tenant_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    handler_name VARCHAR(128) COLLATE utf8mb4_bin NOT NULL,
    event_fingerprint VARCHAR(64),
    aggregate_source VARCHAR(128),
    aggregate_id VARCHAR(128),
    aggregate_version BIGINT,
    processing_token VARCHAR(64),
    outcome VARCHAR(16) DEFAULT 'PENDING',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_inbox_tenant_consumer_event (tenant_id, handler_name, event_id),
    KEY idx_consumed_event_id (event_id),
    KEY idx_inbox_tenant_handler (tenant_id, handler_name),
    KEY idx_inbox_aggregate (aggregate_source, aggregate_id),
    KEY idx_inbox_outcome (outcome, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS outbox_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) COLLATE utf8mb4_bin,
    tenant_id VARCHAR(64) COLLATE utf8mb4_bin,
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
    lease_until DATETIME(3),
    KEY idx_unprocessed (processed_at, created_at),
    KEY idx_outbox_event_id (event_id),
    KEY idx_outbox_tenant (tenant_id, source_service),
    KEY idx_outbox_lease (lease_token, lease_until)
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
