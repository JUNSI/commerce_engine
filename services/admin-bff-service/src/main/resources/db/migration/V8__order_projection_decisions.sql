-- Existing projections have no decision or payment method to infer.
ALTER TABLE orders
    ADD COLUMN ecom_decision VARCHAR(32),
    ADD COLUMN ecom_comment VARCHAR(256),
    ADD COLUMN payment_method VARCHAR(32),
    ADD COLUMN version INT NOT NULL DEFAULT 0;
