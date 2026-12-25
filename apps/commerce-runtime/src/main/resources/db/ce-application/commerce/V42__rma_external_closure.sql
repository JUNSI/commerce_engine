-- Gap closure A-04: RMA external closure references (OMS return/exchange, carrier booking,
-- restock and failure visibility). Additive idempotent columns.

ALTER TABLE commerce_return_requests ADD COLUMN IF NOT EXISTS oms_return_no VARCHAR(128);
ALTER TABLE commerce_return_requests ADD COLUMN IF NOT EXISTS oms_exchange_no VARCHAR(128);
ALTER TABLE commerce_return_requests ADD COLUMN IF NOT EXISTS replacement_order_no VARCHAR(64);
ALTER TABLE commerce_return_requests ADD COLUMN IF NOT EXISTS oms_status VARCHAR(64);
ALTER TABLE commerce_return_requests ADD COLUMN IF NOT EXISTS carrier_booking_no VARCHAR(128);
ALTER TABLE commerce_return_requests ADD COLUMN IF NOT EXISTS restock_status VARCHAR(32);
ALTER TABLE commerce_return_requests ADD COLUMN IF NOT EXISTS external_failure_reason VARCHAR(512);
