-- Generic ownership recorder table used by AsyncOwnershipRecorder.
CREATE TABLE IF NOT EXISTS ownership_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    aggregate_no VARCHAR(128),
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    external_owner_id VARCHAR(128),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_ownership_record (aggregate_type, aggregate_id),
    KEY idx_ownership_tenant (tenant_id, aggregate_type),
    KEY idx_ownership_no (aggregate_type, aggregate_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
