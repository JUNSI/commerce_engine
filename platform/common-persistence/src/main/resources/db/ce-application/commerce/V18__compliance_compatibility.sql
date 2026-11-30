-- Current Commerce entity compatibility only; no seeds, definition approval or external action.
CREATE TABLE compliance_rules (
    active bit,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    severity VARCHAR(16),
    rule_type VARCHAR(24),
    rule_code VARCHAR(32) NOT NULL,
    expression VARCHAR(512),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_rule_code ON compliance_rules (rule_code);

CREATE INDEX idx_rule_type ON compliance_rules (rule_type);

CREATE INDEX idx_rule_active ON compliance_rules (active);

ALTER TABLE compliance_rules ADD CONSTRAINT uk_compliance_rules_rule_code UNIQUE (rule_code);

CREATE TABLE compliance_blacklist (
    created_at DATETIME(6),
    expiry_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    type VARCHAR(16),
    value VARCHAR(128),
    reason VARCHAR(256),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_bl_type ON compliance_blacklist (type);

CREATE INDEX idx_bl_value ON compliance_blacklist (value);

CREATE TABLE compliance_checks (
    passed bit,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    channel VARCHAR(16),
    rule_version VARCHAR(16),
    check_no VARCHAR(32) NOT NULL,
    customer_id VARCHAR(64),
    order_id VARCHAR(64),
    rule_id VARCHAR(64),
    result_json VARCHAR(2000),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE compliance_checks ADD CONSTRAINT uk_compliance_checks_check_no UNIQUE (check_no);
