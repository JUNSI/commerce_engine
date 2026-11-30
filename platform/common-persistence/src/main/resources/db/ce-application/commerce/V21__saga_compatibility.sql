-- Current Commerce entity compatibility only; no seeds, definition approval or external action.
-- saga_definitions.version is its INTEGER content version, not an AuditEntity counter.
CREATE TABLE saga_definitions (
    active bit,
    version INTEGER,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    created_by VARCHAR(64),
    saga_type VARCHAR(64) NOT NULL,
    updated_by VARCHAR(64),
    saga_name VARCHAR(128),
    description VARCHAR(512),
    yaml_content TEXT NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE saga_definitions ADD CONSTRAINT uk_saga_definitions_saga_type UNIQUE (saga_type);

CREATE TABLE saga_instances (
    current_step INTEGER,
    dry_run bit,
    total_steps INTEGER,
    completed_at DATETIME(6),
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    lock_expires_at DATETIME(6),
    locked_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    payload VARCHAR(4000),
    locked_by VARCHAR(255),
    saga_key VARCHAR(255) NOT NULL,
    saga_type VARCHAR(255) NOT NULL,
    status VARCHAR(255) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE saga_instances ADD CONSTRAINT uk_saga_instances_saga_key UNIQUE (saga_key);

CREATE TABLE saga_steps (
    async_step bit,
    compensated bit,
    max_retry INTEGER,
    step_index INTEGER NOT NULL,
    completed_at DATETIME(6),
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    saga_instance_id BIGINT NOT NULL,
    started_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    step_timeout VARCHAR(16),
    timeout_action VARCHAR(32),
    wait_condition VARCHAR(64),
    input_schema VARCHAR(256),
    output_schema VARCHAR(256),
    on_result_mapping VARCHAR(512),
    error_message VARCHAR(2000),
    action_type VARCHAR(255),
    compensate_action VARCHAR(255),
    service_name VARCHAR(255),
    status VARCHAR(255),
    step_name VARCHAR(255) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
