-- Local append-only integration governance audit events. Admin BFF pulls these events
-- into its unified admin_audit_logs ledger; Integration Runtime never calls Admin BFF.
CREATE TABLE IF NOT EXISTS integration_audit_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    workspace_id VARCHAR(64),
    operator VARCHAR(128),
    action VARCHAR(64) NOT NULL,
    entity_type VARCHAR(64) NOT NULL,
    entity_id VARCHAR(128) NOT NULL,
    result VARCHAR(32) NOT NULL,
    trace_id VARCHAR(64),
    before_snapshot VARCHAR(4000),
    after_snapshot VARCHAR(4000),
    request_path VARCHAR(512),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_integration_audit_created (created_at),
    KEY idx_integration_audit_tenant (tenant_id, workspace_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
