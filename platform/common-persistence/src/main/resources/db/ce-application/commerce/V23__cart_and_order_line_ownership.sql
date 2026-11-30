-- Checkouts capture a selling scope and order lines retain explicit external inventory references.
-- Local stock holds and older records remain unchanged and are not used to infer external authority.
CREATE TABLE cart_ownership (
    cart_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (cart_id),
    CONSTRAINT fk_cart_ownership_cart FOREIGN KEY (cart_id) REFERENCES carts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

ALTER TABLE order_items ADD CONSTRAINT uk_order_item_id_order UNIQUE (id, order_id);

CREATE TABLE order_line_stock_snapshot (
    order_item_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    stock_owner_id VARCHAR(128) NOT NULL,
    stock_node_id VARCHAR(128) NOT NULL,
    external_reservation_id VARCHAR(128),
    version BIGINT NOT NULL,
    PRIMARY KEY (order_item_id),
    CONSTRAINT fk_order_stock_line FOREIGN KEY (order_item_id, order_id) REFERENCES order_items(id, order_id),
    CONSTRAINT fk_order_stock_ownership FOREIGN KEY (order_id) REFERENCES order_ownership(order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
