-- Inbox table with tenant, fingerprint, aggregate version and outcome tracking.
-- Portable MySQL/H2 DDL; runtime databases start empty and create the final shape here.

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
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE UNIQUE INDEX uk_consumed_event_handler ON consumed_events(tenant_id, handler_name, event_id);
CREATE INDEX idx_event_id ON consumed_events(event_id);
CREATE INDEX idx_inbox_tenant_handler ON consumed_events(tenant_id, handler_name);
CREATE INDEX idx_inbox_aggregate ON consumed_events(aggregate_source, aggregate_id);
CREATE INDEX idx_inbox_outcome ON consumed_events(outcome, created_at);
