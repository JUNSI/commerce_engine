-- OutboxEvent 扩展字段
ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS event_id VARCHAR(64) AFTER id,
    ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64) AFTER event_id,
    ADD COLUMN IF NOT EXISTS source_service VARCHAR(128) AFTER tenant_id,
    ADD COLUMN IF NOT EXISTS release_id VARCHAR(128) AFTER trace_id,
    ADD COLUMN IF NOT EXISTS correlation_id VARCHAR(128) AFTER release_id,
    ADD COLUMN IF NOT EXISTS channel VARCHAR(64) AFTER correlation_id,
    ADD COLUMN IF NOT EXISTS store_code VARCHAR(64) AFTER channel,
    ADD COLUMN IF NOT EXISTS biz_key VARCHAR(256) AFTER store_code,
    ADD COLUMN IF NOT EXISTS lease_token VARCHAR(64) AFTER processed_at,
    ADD COLUMN IF NOT EXISTS lease_until TIMESTAMP AFTER lease_token;

CREATE INDEX IF NOT EXISTS idx_outbox_event_id ON outbox_events(event_id);
CREATE INDEX IF NOT EXISTS idx_outbox_tenant ON outbox_events(tenant_id, source_service);
CREATE INDEX IF NOT EXISTS idx_outbox_lease ON outbox_events(lease_token, lease_until);

-- inbox_aggregate_versions 表（InboxProcessor 版本追踪）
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
