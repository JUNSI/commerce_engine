-- V4__presale_support.sql
-- Add pre-sale and deposit support to campaigns

ALTER TABLE campaigns
    ADD COLUMN pre_sale BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN deposit_type VARCHAR(16),
    ADD COLUMN deposit_value DECIMAL(12,2),
    ADD COLUMN deposit_due_days INT,
    ADD COLUMN final_payment_due_days INT,
    ADD COLUMN eligibility_rules JSON,
    ADD COLUMN applicable_boutiques TEXT,
    ADD COLUMN review_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    ADD KEY idx_pre_sale (pre_sale),
    ADD KEY idx_review_status (review_status);