-- Versioned management policy releases and their immutable audit trail.
-- Idempotent so it is safe when upgrading databases that already received the
-- governance tables through an earlier platform bootstrap.

CREATE TABLE IF NOT EXISTS policy_releases (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    release_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    content_hash VARCHAR(64) NOT NULL,
    content_json LONGTEXT NOT NULL,
    manifest_json LONGTEXT NOT NULL,
    manifest_signature VARCHAR(512) NOT NULL,
    parent_release_id BIGINT,
    created_by VARCHAR(128) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    approved_by VARCHAR(128),
    approved_at DATETIME(3),
    activated_at DATETIME(3),
    expires_at DATETIME(3),
    revoked_at DATETIME(3),
    UNIQUE KEY uk_policy_release_no (release_no),
    KEY idx_policy_release_scope (tenant_id, maison_id, status),
    KEY idx_policy_release_active (tenant_id, maison_id, activated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS policy_release_audit (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    release_no VARCHAR(64) NOT NULL,
    action VARCHAR(32) NOT NULL,
    actor VARCHAR(128) NOT NULL,
    comment VARCHAR(1024),
    content_hash VARCHAR(64),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_policy_release_audit (release_no, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Shared platform outbox tables (also present in classpath:db/migration/V2).
-- Management runtime loads its application migrations directly, so include
-- idempotent copies here to keep the runtime schema self-contained.
CREATE TABLE IF NOT EXISTS outbox_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload TEXT NOT NULL,
    destination VARCHAR(128),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    processed_at DATETIME(3),
    KEY idx_unprocessed (processed_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS consumed_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) NOT NULL UNIQUE,
    event_type VARCHAR(128) NOT NULL,
    handler_name VARCHAR(128) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_event_id (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS dead_letter_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload TEXT,
    error_message VARCHAR(2048),
    stack_trace TEXT,
    retry_count INT DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    resolved_at DATETIME(3),
    KEY idx_unresolved (resolved_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
