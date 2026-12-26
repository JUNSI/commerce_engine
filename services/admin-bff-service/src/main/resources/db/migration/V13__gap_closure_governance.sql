-- Gap closure: reconciliation work items, privacy lifecycle, PDP delegations/access reviews, OIDC refresh tokens and audit hash chain.
CREATE TABLE IF NOT EXISTS reconciliation_work_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    work_item_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    domain VARCHAR(64) NOT NULL,
    task_key VARCHAR(128),
    external_ref VARCHAR(128),
    order_no VARCHAR(64),
    discrepancy_type VARCHAR(64) NOT NULL,
    severity VARCHAR(24),
    status VARCHAR(24) NOT NULL,
    assignee VARCHAR(128),
    reason VARCHAR(512),
    payload_json TEXT,
    last_action VARCHAR(64),
    last_action_by VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3),
    resolved_at DATETIME(3),
    UNIQUE KEY uk_reconciliation_work_item_no (work_item_no),
    KEY idx_reconciliation_scope (tenant_id, maison_id, domain, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS privacy_legal_holds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    customer_id VARCHAR(128) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_by VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    released_at DATETIME(3),
    released_by VARCHAR(128),
    KEY idx_privacy_hold (tenant_id, customer_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS privacy_erasure_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    erasure_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    customer_id VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL,
    reason VARCHAR(512),
    requested_by VARCHAR(128),
    details_json TEXT,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_privacy_erasure_no (erasure_no),
    KEY idx_privacy_erasure_customer (tenant_id, customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS pdp_delegations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    delegation_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    delegator VARCHAR(128) NOT NULL,
    delegatee VARCHAR(128) NOT NULL,
    permissions VARCHAR(2048) NOT NULL,
    scope_json TEXT,
    status VARCHAR(24) NOT NULL,
    expires_at DATETIME(3),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    revoked_at DATETIME(3),
    revoked_by VARCHAR(128),
    UNIQUE KEY uk_pdp_delegation_no (delegation_no),
    KEY idx_pdp_delegation_tenant (tenant_id, delegatee, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS access_review_campaigns (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    campaign_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    name VARCHAR(256) NOT NULL,
    status VARCHAR(24) NOT NULL,
    due_at DATETIME(3),
    created_by VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    completed_at DATETIME(3),
    summary_json TEXT,
    UNIQUE KEY uk_access_review_campaign_no (campaign_no),
    KEY idx_access_review_tenant (tenant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS access_review_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    campaign_id BIGINT NOT NULL,
    subject VARCHAR(128),
    username VARCHAR(128),
    roles VARCHAR(1024),
    permission_scope VARCHAR(1024),
    status VARCHAR(24) NOT NULL,
    reviewer VARCHAR(128),
    decided_at DATETIME(3),
    note VARCHAR(512),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_access_review_items_campaign (campaign_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS admin_refresh_tokens (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    token_hash VARCHAR(128) NOT NULL,
    jti VARCHAR(64),
    subject VARCHAR(128),
    username VARCHAR(128),
    roles_json TEXT,
    issued_at DATETIME(3),
    expires_at DATETIME(3),
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    revoked_reason VARCHAR(256),
    rotated_to_hash VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_admin_refresh_hash (token_hash),
    KEY idx_admin_refresh_subject (subject, username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS dead_letter_operations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    action VARCHAR(24) NOT NULL,
    operator VARCHAR(128),
    note VARCHAR(512),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_dlq_op_event (event_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE admin_audit_logs ADD COLUMN IF NOT EXISTS recorded_at DATETIME(3);
ALTER TABLE admin_audit_logs ADD COLUMN IF NOT EXISTS sequence_no BIGINT;
ALTER TABLE admin_audit_logs ADD COLUMN IF NOT EXISTS prev_hash VARCHAR(64);
ALTER TABLE admin_audit_logs ADD COLUMN IF NOT EXISTS entry_hash VARCHAR(64);
