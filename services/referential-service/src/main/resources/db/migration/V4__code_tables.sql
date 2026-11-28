CREATE TABLE IF NOT EXISTS code_tables (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    table_code VARCHAR(64) NOT NULL UNIQUE,
    description VARCHAR(128) NOT NULL,
    scope VARCHAR(16),
    tenant_id VARCHAR(64),
    effective_from DATE,
    effective_to DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS code_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    table_code VARCHAR(64) NOT NULL,
    item_code VARCHAR(64) NOT NULL,
    item_value VARCHAR(256) NOT NULL,
    locale VARCHAR(16) NOT NULL DEFAULT 'zh_CN',
    sort_order INT,
    parent_code VARCHAR(64),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_ci_table_locale (table_code, locale)
);
