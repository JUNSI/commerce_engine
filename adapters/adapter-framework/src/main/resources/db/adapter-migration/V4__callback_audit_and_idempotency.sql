-- Tenant-scoped callback audit and idempotency support for standalone adapters.
-- Version 4 is used because the shared runtime classpath contains platform db/migration V2__outbox.sql.

ALTER TABLE message_audits ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64);
ALTER TABLE message_audits ADD COLUMN IF NOT EXISTS payload_hash VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_audit_tenant ON message_audits(tenant_id);
CREATE INDEX IF NOT EXISTS idx_audit_dedup
    ON message_audits(tenant_id, vendor, direction, biz_key, payload_hash);

CREATE TABLE IF NOT EXISTS integration_callbacks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    vendor VARCHAR(64) NOT NULL,
    biz_key VARCHAR(256) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    received_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_integration_callback UNIQUE (tenant_id, vendor, biz_key, payload_hash)
);

CREATE INDEX IF NOT EXISTS idx_integration_callback_received ON integration_callbacks(received_at);
