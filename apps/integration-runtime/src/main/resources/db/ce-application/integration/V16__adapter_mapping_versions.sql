-- B-01: versioned adapter field mappings with maker-checker and active/retired lifecycle.
CREATE TABLE IF NOT EXISTS integration_adapter_mappings (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    provider VARCHAR(64) NOT NULL,
    direction VARCHAR(32) NOT NULL,
    mapping_key VARCHAR(128) NOT NULL,
    version_no INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    mapping_json TEXT NOT NULL,
    checksum VARCHAR(64) NOT NULL,
    created_by VARCHAR(128),
    approved_by VARCHAR(128),
    activated_by VARCHAR(128),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    approved_at DATETIME(3),
    activated_at DATETIME(3),
    retired_at DATETIME(3),
    UNIQUE KEY uk_adapter_mapping_version (tenant_id, maison_id, provider, direction, mapping_key, version_no),
    KEY idx_adapter_mapping_status (tenant_id, provider, direction, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
