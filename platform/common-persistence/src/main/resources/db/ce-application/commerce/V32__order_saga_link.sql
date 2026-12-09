-- A Saga is linked at admission; historical rows are preserved without guessed links.
ALTER TABLE order_ownership ADD UNIQUE KEY uk_order_id_selling_scope
    (order_id, tenant_id, maison_id, market_id, selling_legal_entity_id);
ALTER TABLE saga_instance_ownership ADD UNIQUE KEY uk_saga_id_selling_scope
    (saga_instance_id, tenant_id, maison_id, market_id, selling_legal_entity_id);
ALTER TABLE saga_steps ADD KEY idx_saga_step_trace (saga_instance_id, step_index, id);

CREATE TABLE order_saga_link (
    saga_instance_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    PRIMARY KEY (saga_instance_id),
    KEY idx_order_saga_read (order_id, tenant_id, maison_id, market_id, selling_legal_entity_id, saga_instance_id),
    CONSTRAINT fk_order_saga_order_scope FOREIGN KEY (order_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
        REFERENCES order_ownership (order_id, tenant_id, maison_id, market_id, selling_legal_entity_id),
    CONSTRAINT fk_order_saga_instance_scope FOREIGN KEY (saga_instance_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
        REFERENCES saga_instance_ownership (saga_instance_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
