-- Commerce stores verified observations over its own orders. This is not a carrier ledger.
CREATE TABLE order_logistics_observation (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    source_key BINARY(32) NOT NULL,
    event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    shipment_id VARCHAR(128) NOT NULL,
    carrier VARCHAR(64),
    event_kind VARCHAR(16) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_logistics_source_event (tenant_id, source_key, event_id),
    KEY idx_order_logistics_trace (order_id, occurred_at, id),
    CONSTRAINT chk_order_logistics_kind CHECK (event_kind IN ('SHIPPED', 'DELIVERED')),
    CONSTRAINT fk_order_logistics_owner FOREIGN KEY (order_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
        REFERENCES order_ownership (order_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
