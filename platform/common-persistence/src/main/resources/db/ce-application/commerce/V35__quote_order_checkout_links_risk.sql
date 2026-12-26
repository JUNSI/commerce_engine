-- P0-12 trusted quote snapshot composition, checkout linkage and persisted risk decisions.

ALTER TABLE price_book ADD COLUMN IF NOT EXISTS price_version VARCHAR(64);

ALTER TABLE quotes ADD COLUMN IF NOT EXISTS cart_id VARCHAR(64);
ALTER TABLE quotes ADD COLUMN IF NOT EXISTS checkout_cart_id VARCHAR(64);
ALTER TABLE quotes ADD COLUMN IF NOT EXISTS price_source_version VARCHAR(64);
ALTER TABLE quotes ADD COLUMN IF NOT EXISTS rounding_mode VARCHAR(16);

ALTER TABLE quote_lines ADD COLUMN IF NOT EXISTS price_version VARCHAR(64);
ALTER TABLE quote_lines ADD COLUMN IF NOT EXISTS rounding_mode VARCHAR(16);
ALTER TABLE quote_lines ADD COLUMN IF NOT EXISTS checkout_line_id VARCHAR(64);
ALTER TABLE quote_lines ADD COLUMN IF NOT EXISTS master_line_id VARCHAR(64);
ALTER TABLE quote_lines ADD COLUMN IF NOT EXISTS breakdown_json TEXT;

ALTER TABLE order_quote_links ADD COLUMN IF NOT EXISTS cart_no VARCHAR(64);
ALTER TABLE order_quote_links ADD COLUMN IF NOT EXISTS checkout_cart_no VARCHAR(64);

CREATE TABLE IF NOT EXISTS order_risk_decisions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    quote_no VARCHAR(64),
    decision VARCHAR(32) NOT NULL,
    provider VARCHAR(64) NOT NULL,
    reason VARCHAR(512),
    simulated BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_order_risk_order (tenant_id, order_no, created_at),
    KEY idx_order_risk_quote (tenant_id, quote_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE order_items ADD COLUMN IF NOT EXISTS price_source VARCHAR(64);
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS price_version VARCHAR(64);
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS rounding_mode VARCHAR(16);
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS quote_line_id VARCHAR(64);
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS checkout_line_id VARCHAR(64);
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS master_line_id VARCHAR(64);
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS breakdown_json TEXT;
