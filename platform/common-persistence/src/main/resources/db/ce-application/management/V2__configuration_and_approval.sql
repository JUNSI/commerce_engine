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

CREATE TABLE approval_chains (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    chain_code VARCHAR(32) NOT NULL,
    chain_name VARCHAR(128) NOT NULL,
    description TEXT,
    config_yaml TEXT NOT NULL,
    enabled BOOLEAN NOT NULL,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_approval_chain_code (chain_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE approval_instances (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    instance_no VARCHAR(32) NOT NULL,
    chain_code VARCHAR(32) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id VARCHAR(64) NOT NULL,
    initiator VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL,
    current_step INT NOT NULL,
    total_steps INT NOT NULL,
    started_at DATETIME(6) NOT NULL,
    completed_at DATETIME(6),
    expires_at DATETIME(6),
    reason TEXT,
    result TEXT,
    lock_key VARCHAR(128),
    sod_checked BOOLEAN NOT NULL,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_approval_instance_no (instance_no),
    KEY idx_ai_chain (chain_code, status),
    KEY idx_ai_target (target_type, target_id),
    KEY idx_ai_initiator (initiator, status),
    KEY idx_ai_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE approval_steps (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    instance_id BIGINT NOT NULL,
    step_order INT NOT NULL,
    role VARCHAR(32) NOT NULL,
    assignee VARCHAR(64),
    delegatee VARCHAR(64),
    action VARCHAR(16),
    status VARCHAR(16) NOT NULL,
    comment TEXT,
    decided_at DATETIME(6),
    due_at DATETIME(6),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_approval_instance_step (instance_id, step_order),
    CONSTRAINT fk_approval_step_instance FOREIGN KEY (instance_id) REFERENCES approval_instances(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE config_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    config_key VARCHAR(128) NOT NULL,
    config_value TEXT,
    scope VARCHAR(32),
    changed_by VARCHAR(64) NOT NULL,
    change_type VARCHAR(16) NOT NULL,
    previous_value TEXT,
    approval_instance_no VARCHAR(32),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    KEY idx_ch_key (config_key, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
