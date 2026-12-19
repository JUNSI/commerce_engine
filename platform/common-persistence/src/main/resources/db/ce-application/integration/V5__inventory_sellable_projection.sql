-- P0-24 OMS sellable projection keyed by ownership tuple, node and channel.
CREATE TABLE IF NOT EXISTS inventory_sellable_projections (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_entity_id VARCHAR(64) NOT NULL,
    connector_id VARCHAR(64) NOT NULL,
    node_code VARCHAR(64) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    sku VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    available BOOLEAN NOT NULL DEFAULT FALSE,
    quantity INT NOT NULL DEFAULT 0,
    source VARCHAR(64) NOT NULL,
    version VARCHAR(64) NOT NULL,
    observed_at DATETIME(3) NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    simulated BOOLEAN NOT NULL DEFAULT TRUE,
    message VARCHAR(512),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_sellable_scope (tenant_id, maison_id, market_id, selling_entity_id, node_code, channel, sku),
    KEY idx_sellable_lookup (tenant_id, maison_id, selling_entity_id, sku, channel)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
