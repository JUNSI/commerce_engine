-- Only verified principals can supply these keys. Do not infer them from legacy IDs.
ALTER TABLE order_ownership
    ADD COLUMN principal_key VARBINARY(32) NULL,
    ADD CONSTRAINT chk_order_principal_size CHECK (principal_key IS NULL OR OCTET_LENGTH(principal_key) = 32),
    ADD INDEX idx_order_principal (tenant_id, principal_key, id);

ALTER TABLE cart_ownership
    ADD COLUMN principal_key VARBINARY(32) NULL,
    ADD CONSTRAINT chk_cart_principal_size CHECK (principal_key IS NULL OR OCTET_LENGTH(principal_key) = 32),
    ADD INDEX idx_cart_principal (tenant_id, principal_key, id);
