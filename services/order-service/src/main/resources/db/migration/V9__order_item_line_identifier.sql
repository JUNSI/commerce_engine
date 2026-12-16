-- Existing integer identifiers retain their decimal representation. New lines
-- use the string identifier accepted by OrderController and mapped by OrderItem.
ALTER TABLE order_items MODIFY COLUMN line_id VARCHAR(255) NOT NULL;
