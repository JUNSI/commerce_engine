-- Administrative audit and permission metadata belong to Management.
-- Do not adopt or seed legacy admin role grants or business-transaction tables.
CREATE TABLE admin_audit_logs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    entity_type VARCHAR(64) NOT NULL,
    entity_id VARCHAR(128) NOT NULL,
    action VARCHAR(64) NOT NULL,
    operator VARCHAR(128),
    operator_id VARCHAR(64),
    before_snapshot VARCHAR(4000),
    after_snapshot VARCHAR(4000),
    ip_address VARCHAR(64),
    user_agent VARCHAR(512),
    request_path VARCHAR(512),
    trace_id VARCHAR(64),
    result VARCHAR(32),
    created_at DATETIME(6),
    KEY idx_audit_entity (entity_type, entity_id),
    KEY idx_audit_operator (operator),
    KEY idx_audit_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE roles (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    role_code VARCHAR(64) NOT NULL,
    role_name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    UNIQUE KEY uk_management_role_code (role_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE permissions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    perm_code VARCHAR(128) NOT NULL,
    perm_name VARCHAR(256) NOT NULL,
    module VARCHAR(64),
    description VARCHAR(512),
    created_at DATETIME(6),
    UNIQUE KEY uk_management_permission_code (perm_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE role_permissions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    created_at DATETIME(6),
    UNIQUE KEY uk_management_role_permission (role_id, permission_id),
    CONSTRAINT fk_management_grant_role FOREIGN KEY (role_id) REFERENCES roles(id),
    CONSTRAINT fk_management_grant_permission FOREIGN KEY (permission_id) REFERENCES permissions(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
