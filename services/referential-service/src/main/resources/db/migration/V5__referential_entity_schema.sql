-- V4 definitions predate the version field inherited from AuditEntity.
ALTER TABLE code_tables ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE code_items ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- The two existing JPA models are distinct from V1 referentials.
CREATE TABLE referential (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE referential_entries (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    category VARCHAR(255),
    code VARCHAR(255),
    value VARCHAR(255),
    locale VARCHAR(255),
    sort_order INT,
    active BOOLEAN NOT NULL,
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    INDEX idx_category_active (category, active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
