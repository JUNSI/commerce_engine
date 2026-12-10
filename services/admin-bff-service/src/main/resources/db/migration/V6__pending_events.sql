-- V6__pending_events.sql
-- Pending events for degradation and retry management

CREATE TABLE pending_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_type VARCHAR(64) NOT NULL,
    business_key VARCHAR(128) NOT NULL,
    saga_instance_id BIGINT,
    step_name VARCHAR(64),
    payload TEXT,
    failure_reason VARCHAR(512),
    retry_count INT DEFAULT 0,
    max_retry INT DEFAULT 3,
    status VARCHAR(24) DEFAULT 'PENDING',
    next_retry_at DATETIME,
    resolved_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_business_key (business_key),
    KEY idx_status_created (status, created_at),
    KEY idx_next_retry (status, next_retry_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;