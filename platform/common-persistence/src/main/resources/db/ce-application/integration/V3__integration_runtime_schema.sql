-- Integration runtime schema for callback audit, adapter framework, and outbox extensions.
-- Version 3 avoids the shared platform script db/migration/V2__outbox.sql and adapter framework
-- migrations which live under db/adapter-migration.

ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS event_id VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS source_service VARCHAR(128);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS release_id VARCHAR(128);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS correlation_id VARCHAR(128);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS channel VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS store_code VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS biz_key VARCHAR(256);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS event_version VARCHAR(16) DEFAULT '1.0';
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS aggregate_version BIGINT;
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS lease_token VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS lease_until DATETIME(3);

CREATE INDEX IF NOT EXISTS idx_outbox_event_id ON outbox_events(event_id);
CREATE INDEX IF NOT EXISTS idx_outbox_tenant ON outbox_events(tenant_id, source_service);
CREATE INDEX IF NOT EXISTS idx_outbox_lease ON outbox_events(lease_token, lease_until);

CREATE TABLE IF NOT EXISTS message_audits (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id VARCHAR(64),
    vendor VARCHAR(64) NOT NULL,
    direction VARCHAR(32) NOT NULL,
    biz_key VARCHAR(64) NOT NULL,
    operation VARCHAR(32),
    payload LONGTEXT NOT NULL,
    payload_hash VARCHAR(64),
    response_payload LONGTEXT,
    status VARCHAR(16),
    error_message VARCHAR(512),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_audit_vendor (vendor),
    INDEX idx_audit_tenant (tenant_id),
    INDEX idx_audit_biz_key (biz_key),
    INDEX idx_audit_created (created_at),
    INDEX idx_audit_dedup (tenant_id, vendor, direction, biz_key, payload_hash)
);

CREATE TABLE IF NOT EXISTS field_mappings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    adapter_type VARCHAR(255),
    vendor VARCHAR(255),
    source_field VARCHAR(255),
    target_field VARCHAR(255),
    transform_rule VARCHAR(255),
    active BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(255),
    created_at TIMESTAMP NULL,
    updated_at TIMESTAMP NULL
);

CREATE TABLE IF NOT EXISTS reconciliation_tasks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_code VARCHAR(64) NOT NULL,
    adapter_type VARCHAR(32),
    vendor VARCHAR(64),
    biz_date DATE,
    status VARCHAR(16),
    total_records INT,
    matched_records INT,
    discrepancy_count INT,
    result_summary TEXT,
    created_at TIMESTAMP NULL,
    updated_at TIMESTAMP NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_reconciliation_task_code (task_code)
);

CREATE TABLE IF NOT EXISTS reconciliation_discrepancies (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT,
    biz_no VARCHAR(128),
    discrepancy_type VARCHAR(32),
    platform_amount DECIMAL(18, 2),
    channel_amount DECIMAL(18, 2),
    status VARCHAR(16),
    reason VARCHAR(512),
    resolution TEXT,
    created_at TIMESTAMP NULL,
    updated_at TIMESTAMP NULL,
    version BIGINT NOT NULL DEFAULT 0,
    INDEX idx_reconciliation_discrepancy_task (task_id)
);
