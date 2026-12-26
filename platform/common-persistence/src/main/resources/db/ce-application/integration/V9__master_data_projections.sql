-- Read-only external master-data projection (SAP/CRM/OMS -> Integration Runtime).
-- Engine owns only the projection snapshot and source/sync metadata, never the external master record.

CREATE TABLE IF NOT EXISTS master_data_projections (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    domain VARCHAR(64) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    source_id VARCHAR(255) NOT NULL,
    entity_version VARCHAR(128),
    payload_json LONGTEXT NOT NULL,
    synced_at DATETIME(3),
    sync_status VARCHAR(32) NOT NULL DEFAULT 'SYNCED',
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_master_data_projection (tenant_id, maison_id, domain, source_id),
    KEY idx_master_data_projection_scope (tenant_id, maison_id, domain)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
