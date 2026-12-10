-- V7__presale_order.sql
-- Add pre-sale support to orders

ALTER TABLE orders
    ADD COLUMN order_type VARCHAR(24) DEFAULT 'STANDARD',
    ADD COLUMN deposit_amount DECIMAL(12,2),
    ADD COLUMN deposit_paid BOOLEAN DEFAULT FALSE,
    ADD COLUMN final_amount DECIMAL(12,2),
    ADD COLUMN final_paid BOOLEAN DEFAULT FALSE,
    ADD COLUMN deposit_due_at DATETIME,
    ADD COLUMN final_due_at DATETIME,
    ADD COLUMN applied_campaign_no VARCHAR(32),
    ADD KEY idx_order_type (order_type);