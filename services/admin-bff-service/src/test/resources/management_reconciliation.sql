-- Synthetic fixtures only. The projection head is published only after the scoped snapshot is complete.
CREATE TABLE management_recon_grants (
    tenant_id VARBINARY(256) NOT NULL,
    maison_id VARBINARY(256) NOT NULL,
    market_id VARBINARY(256) NOT NULL,
    seller_id VARBINARY(256) NOT NULL,
    channel VARBINARY(256) NOT NULL,
    vendor VARBINARY(256) NOT NULL,
    subject_id VARBINARY(256) NOT NULL,
    PRIMARY KEY (subject_id, tenant_id, maison_id, market_id, seller_id, channel, vendor)
);
CREATE TABLE management_recon_heads (
    tenant_id VARBINARY(256) NOT NULL,
    maison_id VARBINARY(256) NOT NULL,
    market_id VARBINARY(256) NOT NULL,
    seller_id VARBINARY(256) NOT NULL,
    channel VARBINARY(256) NOT NULL,
    vendor VARBINARY(256) NOT NULL,
    snapshot_id BIGINT NOT NULL,
    valid_until TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (tenant_id, maison_id, market_id, seller_id, channel, vendor)
);
CREATE TABLE management_recon_rows (
    tenant_id VARBINARY(256) NOT NULL,
    maison_id VARBINARY(256) NOT NULL,
    market_id VARBINARY(256) NOT NULL,
    seller_id VARBINARY(256) NOT NULL,
    channel VARBINARY(256) NOT NULL,
    vendor VARBINARY(256) NOT NULL,
    snapshot_id BIGINT NOT NULL,
    id BIGINT PRIMARY KEY,
    reconciliation_no VARCHAR(32) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    currency CHAR(3) NOT NULL,
    platform_amount DECIMAL(19,4) NOT NULL,
    channel_amount DECIMAL(19,4) NOT NULL,
    diff_amount DECIMAL(19,4) NOT NULL,
    state_code VARCHAR(16) NOT NULL,
    match_state VARCHAR(16) NOT NULL,
    observed_ms BIGINT NOT NULL,
    INDEX ix_scoped_recon (tenant_id, maison_id, market_id, seller_id, channel, vendor, snapshot_id, state_code, id)
);
