-- Payment Service Schema Enhancement (P1-1)
ALTER TABLE payments
    ADD COLUMN channel VARCHAR(64) AFTER third_party_tx_id,
    ADD COLUMN pbl_token VARCHAR(128) AFTER channel,
    ADD COLUMN pbl_url VARCHAR(512) AFTER pbl_token,
    ADD COLUMN installment_plan VARCHAR(64) AFTER pbl_url,
    ADD COLUMN installment_periods INT AFTER installment_plan,
    ADD COLUMN metadata TEXT AFTER installment_periods,
    ADD COLUMN parent_id BIGINT AFTER metadata,
    ADD COLUMN is_split BOOLEAN DEFAULT FALSE AFTER parent_id;

ALTER TABLE refunds
    ADD COLUMN third_party_refund_id VARCHAR(128) AFTER reason,
    ADD COLUMN refunded_at DATETIME(3) AFTER third_party_refund_id,
    ADD COLUMN channel VARCHAR(64) AFTER refunded_at;
