-- A-05: preorder tracking fields on fulfillment process (idempotent additive columns).
ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS preorder_no VARCHAR(128);
ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS preorder_status VARCHAR(32);
ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS preorder_expires_at DATETIME(3);
