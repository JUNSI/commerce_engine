-- Integration application-owned platform tables, installed once in its separate catalog.
CREATE TABLE ce_schema_owner(singleton_id TINYINT PRIMARY KEY,owner VARCHAR(64) NOT NULL,scope VARCHAR(32) NOT NULL) ENGINE=InnoDB;
INSERT INTO ce_schema_owner VALUES(1,'${ce_application_owner}','${ce_schema_scope}');
-- Outbox pattern: reliable event publishing
CREATE TABLE IF NOT EXISTS outbox_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload TEXT NOT NULL,
    destination VARCHAR(128),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    processed_at DATETIME(3),
    event_version VARCHAR(16) DEFAULT '1.0',
    aggregate_version BIGINT,
    trace_id VARCHAR(64),
    KEY idx_unprocessed (processed_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Idempotent event consumption deduplication
CREATE TABLE IF NOT EXISTS consumed_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) NOT NULL UNIQUE,
    event_type VARCHAR(128) NOT NULL,
    handler_name VARCHAR(128) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_event_id (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Dead letter queue for failed event processing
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

-- B1-B Idempotency records (R1-313)
CREATE TABLE IF NOT EXISTS idempotency_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    idempotency_key VARCHAR(64) NOT NULL UNIQUE,
    business_key VARCHAR(256),
    request_fingerprint VARCHAR(512),
    response_payload TEXT,
    response_status INT,
    ttl_minutes INT NOT NULL DEFAULT 1440,
    in_flight BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3) NOT NULL,
    KEY idx_idem_key (idempotency_key),
    KEY idx_idem_created (created_at),
    KEY idx_idem_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
