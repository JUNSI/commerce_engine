-- Architecture gap closure: CRM identity verification fact, automatic notification
-- recipient context, shipping address for carrier fulfillment and carrier booking state.
-- All additive/idempotent.

ALTER TABLE orders ADD COLUMN IF NOT EXISTS crm_identity_verified BOOLEAN;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS crm_identity_id VARCHAR(128);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS crm_identity_reason VARCHAR(512);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS notification_channel VARCHAR(32);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS notification_recipient VARCHAR(256);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS notification_locale VARCHAR(16);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS shipping_address_json TEXT;

ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS carrier_booking_no VARCHAR(128);
ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS carrier_label_no VARCHAR(128);
ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS carrier_tracking_no VARCHAR(128);
ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS carrier_status VARCHAR(32);
ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS carrier_error VARCHAR(512);
ALTER TABLE commerce_fulfillment_processes ADD COLUMN IF NOT EXISTS shipping_address_json TEXT;
