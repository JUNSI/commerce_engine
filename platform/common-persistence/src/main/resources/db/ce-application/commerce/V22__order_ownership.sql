-- New scoped writers pin selling ownership independently of the legacy order shape.
-- Preserve old rows and leave their scope unresolved until explicit adoption.
CREATE TABLE order_ownership (
    order_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (order_id),
    CONSTRAINT fk_order_ownership_order FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
