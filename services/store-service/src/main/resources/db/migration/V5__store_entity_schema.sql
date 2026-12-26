-- The legacy V2 hours script also added status, which is already present in V1.
-- Do not change existing statuses or infer capabilities for existing stores.
ALTER TABLE stores
    ADD COLUMN opening_hours TEXT,
    ADD COLUMN boutique_code VARCHAR(255),
    ADD COLUMN sem_code VARCHAR(255),
    ADD COLUMN crm_code VARCHAR(255),
    ADD COLUMN name VARCHAR(255),
    ADD COLUMN country VARCHAR(255),
    ADD COLUMN city VARCHAR(255),
    ADD COLUMN address VARCHAR(255),
    ADD COLUMN pickup BOOLEAN NOT NULL,
    ADD COLUMN bsaod BOOLEAN NOT NULL,
    ADD COLUMN active BOOLEAN NOT NULL,
    ADD COLUMN services VARCHAR(255),
    ADD COLUMN assortments VARCHAR(255),
    ADD COLUMN geo_lat DOUBLE,
    ADD COLUMN geo_lng DOUBLE,
    ADD COLUMN lead_time INT,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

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
