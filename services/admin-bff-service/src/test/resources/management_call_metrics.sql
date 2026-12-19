-- Platform assigns the Management migration version. No attribution of legacy rows.
CREATE TABLE IF NOT EXISTS management_call_metrics (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    attempt_id VARCHAR(36) NOT NULL UNIQUE,
    tenant_id VARBINARY(256) NOT NULL,
    maison_id VARBINARY(256) NOT NULL,
    market_id VARBINARY(256) NOT NULL,
    seller_id VARBINARY(256) NOT NULL,
    channel VARBINARY(256) NOT NULL,
    vendor VARBINARY(256) NOT NULL,
    family VARCHAR(16) NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    duration_ms BIGINT NOT NULL,
    observed_ms BIGINT NOT NULL,
    hour_utc BIGINT NOT NULL,
    INDEX ix_call_scope (tenant_id, maison_id, market_id, seller_id, channel, vendor, hour_utc, id)
);
