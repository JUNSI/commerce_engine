-- InboxProcessor required consumed_events extensions
-- Uses IF NOT EXISTS for safe re-execution

ALTER TABLE consumed_events
    ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64) AFTER event_id,
    ADD COLUMN IF NOT EXISTS event_fingerprint VARCHAR(64) AFTER event_type,
    ADD COLUMN IF NOT EXISTS aggregate_source VARCHAR(128) AFTER event_fingerprint,
    ADD COLUMN IF NOT EXISTS aggregate_id VARCHAR(128) AFTER aggregate_source,
    ADD COLUMN IF NOT EXISTS aggregate_version BIGINT AFTER aggregate_id,
    ADD COLUMN IF NOT EXISTS processing_token VARCHAR(64) AFTER aggregate_version,
    ADD COLUMN IF NOT EXISTS outcome VARCHAR(16) DEFAULT 'PENDING' AFTER processing_token;

CREATE INDEX IF NOT EXISTS idx_inbox_tenant_handler ON consumed_events(tenant_id, handler_name);
CREATE INDEX IF NOT EXISTS idx_inbox_aggregate ON consumed_events(aggregate_source, aggregate_id);
CREATE INDEX IF NOT EXISTS idx_inbox_outcome ON consumed_events(outcome, created_at);
