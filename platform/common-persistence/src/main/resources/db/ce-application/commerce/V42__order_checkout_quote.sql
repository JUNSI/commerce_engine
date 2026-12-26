-- Only accepted checkout orders have a pinned release and trace. Never backfill from current policy.
CREATE TABLE order_checkout_quote (
    order_id BIGINT NOT NULL PRIMARY KEY,
    cart_id BIGINT NOT NULL,
    quote_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_entity_id VARCHAR(64) NOT NULL,
    release_id VARCHAR(128) NOT NULL,
    trace_id VARCHAR(64) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    UNIQUE KEY uk_order_checkout_cart (cart_id),
    UNIQUE KEY uk_order_checkout_quote (quote_id),
    CONSTRAINT fk_quoted_order FOREIGN KEY (order_id) REFERENCES orders(id),
    CONSTRAINT fk_quoted_owner FOREIGN KEY (order_id) REFERENCES order_ownership(order_id),
    CONSTRAINT fk_quoted_cart FOREIGN KEY (cart_id) REFERENCES carts(id),
    CONSTRAINT fk_quoted_snapshot FOREIGN KEY (quote_id) REFERENCES checkout_quote_snapshot(quote_id),
    CONSTRAINT chk_order_checkout_origin CHECK (CHAR_LENGTH(TRIM(release_id)) > 0
        AND CHAR_LENGTH(TRIM(trace_id)) > 0 AND CHAR_LENGTH(TRIM(channel)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
