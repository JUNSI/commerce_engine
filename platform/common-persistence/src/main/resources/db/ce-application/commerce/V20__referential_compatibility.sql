-- Current Commerce entity compatibility only; no seeds, definition approval or external action.
CREATE TABLE referential (
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE referential_entries (
    active bit NOT NULL,
    sort_order INTEGER,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    category VARCHAR(255),
    code VARCHAR(255),
    locale VARCHAR(255),
    value VARCHAR(255),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE code_tables (
    active bit NOT NULL,
    effective_from DATE,
    effective_to DATE,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    scope VARCHAR(16),
    table_code VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64),
    description VARCHAR(128) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE code_tables ADD CONSTRAINT uk_code_tables_table_code UNIQUE (table_code);

CREATE TABLE code_items (
    active bit NOT NULL,
    sort_order INTEGER,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    locale VARCHAR(16),
    item_code VARCHAR(64) NOT NULL,
    parent_code VARCHAR(64),
    table_code VARCHAR(64) NOT NULL,
    item_value VARCHAR(256) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_ci_table_locale ON code_items (table_code, locale);
