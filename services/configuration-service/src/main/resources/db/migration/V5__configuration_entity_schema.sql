-- Configuration owns these definitions and their approval records.
-- Empty catalog only. Existing data needs a reviewed adoption mapping.
CREATE TABLE config_entries (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    config_key VARCHAR(255),
    config_value VARCHAR(255),
    scope VARCHAR(255),
    description VARCHAR(255),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE feature_flags (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    flag_key VARCHAR(255),
    name VARCHAR(255),
    enabled BOOLEAN NOT NULL,
    gray_scale_percent INT,
    white_list VARCHAR(255),
    description VARCHAR(255),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE compliance_rules (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    rule_type VARCHAR(255),
    name VARCHAR(255),
    condition_expr VARCHAR(255),
    action VARCHAR(255),
    active BOOLEAN NOT NULL,
    gray_scale BOOLEAN NOT NULL,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Standalone approval tables predate AuditEntity. Retain existing decisions and history.
ALTER TABLE approval_chains ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE approval_instances ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE approval_steps
    ADD COLUMN updated_at DATETIME(6),
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE config_history
    ADD COLUMN updated_at DATETIME(6),
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
