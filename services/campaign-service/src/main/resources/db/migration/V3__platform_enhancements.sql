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

-- B1-C CloudEvents extensions on outbox_events (R1-303)
ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS event_version VARCHAR(16) DEFAULT '1.0',
    ADD COLUMN IF NOT EXISTS aggregate_version BIGINT;
