-- Pin new Commerce instances to their verified selling scope at creation.
-- Saga keys remain globally generated execution identifiers. Unowned history is preserved.
CREATE TABLE saga_instance_ownership (
    saga_instance_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (saga_instance_id),
    KEY idx_saga_selling_scope (tenant_id, maison_id, market_id, selling_legal_entity_id, saga_instance_id),
    CONSTRAINT fk_saga_instance_ownership FOREIGN KEY (saga_instance_id) REFERENCES saga_instances(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
