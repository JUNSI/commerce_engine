ALTER TABLE carts ADD COLUMN shipping_address VARCHAR(512);
ALTER TABLE carts ADD COLUMN billing_address VARCHAR(512);
ALTER TABLE carts ADD COLUMN invoice_type VARCHAR(16);
ALTER TABLE carts ADD COLUMN total_amount VARCHAR(24);
