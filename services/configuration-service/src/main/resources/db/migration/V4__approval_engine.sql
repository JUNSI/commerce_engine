-- R3-1104: Approval Engine Schema (13+1 chains)
CREATE TABLE IF NOT EXISTS approval_chains (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    chain_code VARCHAR(32) NOT NULL UNIQUE,
    chain_name VARCHAR(128) NOT NULL,
    description TEXT,
    config_yaml TEXT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS approval_instances (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    instance_no VARCHAR(32) NOT NULL UNIQUE,
    chain_code VARCHAR(32) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id VARCHAR(64) NOT NULL,
    initiator VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    current_step INT NOT NULL DEFAULT 0,
    total_steps INT NOT NULL DEFAULT 0,
    started_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at DATETIME(3),
    expires_at DATETIME(3),
    reason TEXT,
    result TEXT,
    lock_key VARCHAR(128),
    sod_checked BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_ai_chain (chain_code, status),
    KEY idx_ai_target (target_type, target_id),
    KEY idx_ai_initiator (initiator, status),
    KEY idx_ai_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS approval_steps (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    instance_id BIGINT NOT NULL,
    step_order INT NOT NULL,
    role VARCHAR(32) NOT NULL,
    assignee VARCHAR(64),
    delegatee VARCHAR(64),
    action VARCHAR(16),
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    comment TEXT,
    decided_at DATETIME(3),
    due_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_step (instance_id, step_order),
    KEY idx_as_instance (instance_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS config_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    config_key VARCHAR(128) NOT NULL,
    config_value TEXT,
    scope VARCHAR(32),
    changed_by VARCHAR(64) NOT NULL,
    change_type VARCHAR(16) NOT NULL,
    previous_value TEXT,
    approval_instance_no VARCHAR(32),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_ch_key (config_key, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
