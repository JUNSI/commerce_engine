ALTER TABLE products ADD COLUMN spu_id VARCHAR(64);
ALTER TABLE products ADD COLUMN attributes TEXT;
CREATE INDEX idx_prod_spu ON products(spu_id);
