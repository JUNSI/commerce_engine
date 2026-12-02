-- Retain the MySQL 8 business-number comparison from the original Commerce catalogs.
-- Only existing ownership rows inherit an identifier. Unresolved rows remain unowned.
ALTER TABLE orders
    MODIFY order_no VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    ADD UNIQUE KEY uk_order_id_number (id, order_no);

ALTER TABLE order_ownership
    ADD COLUMN order_no VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL;

UPDATE order_ownership AS ownership
JOIN orders AS transaction_record ON transaction_record.id = ownership.order_id
SET ownership.order_no = transaction_record.order_no;

ALTER TABLE order_ownership
    MODIFY order_no VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    ADD UNIQUE KEY uk_order_tenant_number (tenant_id, order_no),
    ADD CONSTRAINT fk_order_ownership_order_number FOREIGN KEY (order_id, order_no) REFERENCES orders(id, order_no);

ALTER TABLE orders DROP INDEX uk_order_no;

ALTER TABLE carts
    MODIFY cart_no VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    ADD UNIQUE KEY uk_cart_id_number (id, cart_no);

ALTER TABLE cart_ownership
    ADD COLUMN cart_no VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL;

UPDATE cart_ownership AS ownership
JOIN carts AS transaction_record ON transaction_record.id = ownership.cart_id
SET ownership.cart_no = transaction_record.cart_no;

ALTER TABLE cart_ownership
    MODIFY cart_no VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    ADD UNIQUE KEY uk_cart_tenant_number (tenant_id, cart_no),
    ADD CONSTRAINT fk_cart_ownership_cart_number FOREIGN KEY (cart_id, cart_no) REFERENCES carts(id, cart_no);

ALTER TABLE carts DROP INDEX uk_carts_cart_no;
