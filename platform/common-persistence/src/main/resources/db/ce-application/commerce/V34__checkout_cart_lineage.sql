ALTER TABLE cart_ownership ADD UNIQUE KEY uk_cart_id_selling_scope
    (cart_id, tenant_id, maison_id, market_id, selling_legal_entity_id);
ALTER TABLE cart_items ADD UNIQUE KEY uk_cart_item_id_parent (id, cart_id);

-- New split lines record their physical parent and allocated quantity.
CREATE TABLE checkout_cart_lineage (
    checkout_line_id BIGINT NOT NULL,
    checkout_cart_id BIGINT NOT NULL,
    master_line_id BIGINT NOT NULL,
    master_cart_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    quantity INT NOT NULL,
    PRIMARY KEY (checkout_line_id),
    KEY idx_checkout_lineage_master (master_line_id, master_cart_id, checkout_line_id),
    CONSTRAINT chk_checkout_lineage_quantity CHECK (quantity > 0 AND checkout_cart_id <> master_cart_id),
    CONSTRAINT fk_checkout_lineage_master_line FOREIGN KEY (master_line_id, master_cart_id)
        REFERENCES cart_items (id, cart_id),
    CONSTRAINT fk_checkout_lineage_checkout_line FOREIGN KEY (checkout_line_id, checkout_cart_id)
        REFERENCES cart_items (id, cart_id),
    CONSTRAINT fk_checkout_lineage_master_owner FOREIGN KEY (master_cart_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
        REFERENCES cart_ownership (cart_id, tenant_id, maison_id, market_id, selling_legal_entity_id),
    CONSTRAINT fk_checkout_lineage_checkout_owner FOREIGN KEY (checkout_cart_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
        REFERENCES cart_ownership (cart_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
