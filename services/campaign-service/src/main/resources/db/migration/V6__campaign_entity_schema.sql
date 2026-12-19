-- Standalone Campaign only. The guard refuses populated legacy campaigns before any DDL.
-- Match the Commerce mapping without synthesizing campaign facts or ownership.
ALTER TABLE campaigns
    ADD COLUMN campaign_no VARCHAR(32) NOT NULL,
    ADD UNIQUE KEY uk_campaign_no (campaign_no),
    ADD COLUMN name VARCHAR(128) NOT NULL,
    ADD COLUMN type VARCHAR(16) NOT NULL,
    ADD COLUMN description VARCHAR(512),
    ADD COLUMN start_at DATETIME(6) NOT NULL,
    ADD COLUMN end_at DATETIME(6) NOT NULL,
    ADD COLUMN discount_type VARCHAR(16),
    ADD COLUMN discount_value DECIMAL(12,2),
    ADD COLUMN min_order_amount DECIMAL(12,2),
    ADD COLUMN max_discount_amount DECIMAL(12,2),
    ADD COLUMN applicable_skus TEXT,
    ADD COLUMN applicable_categories TEXT,
    ADD COLUMN customer_segments TEXT,
    ADD COLUMN usage_limit INT,
    ADD COLUMN usage_count INT NOT NULL,
    ADD COLUMN per_customer_limit INT,
    ADD COLUMN channel VARCHAR(16) NOT NULL,
    ADD COLUMN priority INT NOT NULL,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE campaign_ownership (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    campaign_id BIGINT NOT NULL UNIQUE,
    campaign_code VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Common event entities. Do not infer tenant or event identities for existing rows.
ALTER TABLE consumed_events
    ADD COLUMN tenant_id VARCHAR(64) COLLATE utf8mb4_bin,
    ADD COLUMN event_fingerprint VARCHAR(64),
    ADD COLUMN aggregate_source VARCHAR(128),
    ADD COLUMN aggregate_id VARCHAR(128),
    ADD COLUMN aggregate_version BIGINT,
    ADD COLUMN processing_token VARCHAR(64),
    ADD COLUMN outcome VARCHAR(16),
    ADD INDEX idx_inbox_tenant_handler (tenant_id, handler_name),
    ADD INDEX idx_inbox_aggregate (aggregate_source, aggregate_id);

ALTER TABLE outbox_events
    ADD COLUMN event_id VARCHAR(64) COLLATE utf8mb4_bin,
    ADD COLUMN tenant_id VARCHAR(64) COLLATE utf8mb4_bin,
    ADD COLUMN source_service VARCHAR(128),
    ADD COLUMN trace_id VARCHAR(64),
    ADD COLUMN release_id VARCHAR(128),
    ADD COLUMN correlation_id VARCHAR(128),
    ADD COLUMN channel VARCHAR(64),
    ADD COLUMN store_code VARCHAR(64),
    ADD COLUMN biz_key VARCHAR(256),
    ADD COLUMN lease_token VARCHAR(64),
    ADD COLUMN lease_until DATETIME(3),
    ADD INDEX idx_outbox_event_id (event_id),
    ADD INDEX idx_outbox_tenant (tenant_id, source_service),
    ADD INDEX idx_outbox_lease (lease_token, lease_until);

CREATE TABLE inbox_aggregate_versions (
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
