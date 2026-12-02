ALTER TABLE cart_ownership ADD COLUMN guest_owner_key VARBINARY(32) NULL;
ALTER TABLE order_ownership ADD COLUMN guest_owner_key VARBINARY(32) NULL;
