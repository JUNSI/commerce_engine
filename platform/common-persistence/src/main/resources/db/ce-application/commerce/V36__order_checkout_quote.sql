-- Associate only new quoted orders with the exact Commerce checkout and quote used.
ALTER TABLE checkout_quote_snapshot ADD UNIQUE KEY uk_checkout_quote_cart_scope
    (quote_id, cart_id, tenant_id, maison_id, market_id, selling_legal_entity_id);

CREATE TABLE order_checkout_quote (
    order_id BIGINT NOT NULL,
    cart_id BIGINT NOT NULL,
    quote_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    PRIMARY KEY (order_id),
    UNIQUE KEY uk_order_checkout_cart (cart_id),
    CONSTRAINT fk_order_checkout_order FOREIGN KEY (order_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
        REFERENCES order_ownership (order_id, tenant_id, maison_id, market_id, selling_legal_entity_id),
    CONSTRAINT fk_order_checkout_quote FOREIGN KEY (quote_id, cart_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
        REFERENCES checkout_quote_snapshot (quote_id, cart_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
