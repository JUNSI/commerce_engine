-- Current Commerce entity compatibility only; no seeds, definition approval or external action.
CREATE TABLE detection_rules (
    active bit,
    priority INTEGER,
    score INTEGER,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    action VARCHAR(16),
    name VARCHAR(128),
    condition_expr VARCHAR(512),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_dr_active ON detection_rules (active);

CREATE TABLE detection_whitelists (
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    type VARCHAR(16),
    value VARCHAR(128),
    reason VARCHAR(256),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_wl_type ON detection_whitelists (type);

CREATE INDEX idx_wl_value ON detection_whitelists (value);

CREATE TABLE device_fingerprints (
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    trust_level VARCHAR(16),
    screen_resolution VARCHAR(32),
    fingerprint VARCHAR(256),
    user_agent VARCHAR(512),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_fp_hash ON device_fingerprints (fingerprint);

CREATE TABLE risk_checks (
    risk_score INTEGER,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    channel VARCHAR(16),
    decision VARCHAR(16),
    device_trust_level VARCHAR(16),
    check_no VARCHAR(32) NOT NULL,
    customer_id VARCHAR(64),
    order_id VARCHAR(64),
    triggered_rules_json VARCHAR(2000),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE risk_checks ADD CONSTRAINT uk_risk_checks_check_no UNIQUE (check_no);
