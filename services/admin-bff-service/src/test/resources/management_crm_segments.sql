-- Candidate for the Platform Management migration. No inference from legacy vendor or segment IDs.
CREATE TABLE IF NOT EXISTS management_crm_segment_grants (
    subject_id VARBINARY(256) NOT NULL,
    tenant_id VARBINARY(256) NOT NULL,
    maison_id VARBINARY(256) NOT NULL,
    market_id VARBINARY(256) NOT NULL,
    seller_id VARBINARY(256) NOT NULL,
    vendor VARBINARY(256) NOT NULL,
    channel VARBINARY(256) NOT NULL,
    can_edit BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (subject_id, tenant_id, maison_id, market_id, seller_id, vendor, channel)
);

CREATE TABLE IF NOT EXISTS management_crm_segments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id VARBINARY(256) NOT NULL,
    maison_id VARBINARY(256) NOT NULL,
    market_id VARBINARY(256) NOT NULL,
    seller_id VARBINARY(256) NOT NULL,
    vendor VARBINARY(256) NOT NULL,
    channel VARBINARY(256) NOT NULL,
    segment_id VARBINARY(512) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    segment_type VARCHAR(32) NOT NULL,
    criteria VARCHAR(2000),
    active BOOLEAN NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE (tenant_id, maison_id, market_id, seller_id, vendor, channel, segment_id)
);
