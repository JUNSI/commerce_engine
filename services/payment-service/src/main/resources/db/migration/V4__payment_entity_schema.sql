-- V4 repairs the standalone service schema after the duplicate V3 migration was removed.
-- Preserve V1, V2 and V3__platform_enhancements checksums.
ALTER TABLE payments
    ADD COLUMN order_no VARCHAR(255),
    ADD INDEX idx_payment_order_no (order_no),
    MODIFY COLUMN currency VARCHAR(3),
    ADD COLUMN payment_method VARCHAR(255),
    ADD COLUMN paid_at DATETIME(6),
    ADD COLUMN expired_at DATETIME(6),
    ADD COLUMN third_party_tx_id VARCHAR(255),
    ADD COLUMN channel VARCHAR(255),
    ADD COLUMN pbl_token VARCHAR(255),
    ADD COLUMN pbl_url VARCHAR(255),
    ADD COLUMN installment_plan VARCHAR(255),
    ADD COLUMN installment_periods INT,
    ADD COLUMN antifraud_score INT,
    ADD COLUMN metadata VARCHAR(4000),
    ADD COLUMN parent_id BIGINT,
    ADD COLUMN is_split BOOLEAN;

-- Keep legacy references intact. A legacy sub-number is not a new gateway transaction ID.
ALTER TABLE payment_transactions
    MODIFY COLUMN sub_no VARCHAR(40),
    MODIFY COLUMN txn_type VARCHAR(16),
    MODIFY COLUMN status VARCHAR(32),
    ADD COLUMN tx_no VARCHAR(64),
    ADD COLUMN type VARCHAR(32),
    ADD COLUMN created_at DATETIME(6),
    ADD COLUMN currency VARCHAR(8),
    ADD COLUMN gateway_response VARCHAR(512),
    ADD UNIQUE KEY uk_payment_transaction_no (tx_no),
    ADD CONSTRAINT chk_transaction_identity CHECK (
        (sub_no IS NOT NULL AND txn_type IS NOT NULL) OR
        (tx_no IS NOT NULL AND type IS NOT NULL AND status IS NOT NULL)
    );

CREATE TABLE refunds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_id BIGINT NOT NULL,
    refund_no VARCHAR(255) NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(255) NOT NULL,
    reason VARCHAR(255),
    third_party_refund_id VARCHAR(255),
    refunded_at DATETIME(6),
    channel VARCHAR(255),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_refund_no (refund_no),
    KEY idx_refund_payment (payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE reconciliation_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reconciliation_no VARCHAR(255),
    channel VARCHAR(255),
    order_no VARCHAR(255),
    payment_no VARCHAR(255),
    platform_amount DECIMAL(18,2),
    channel_amount DECIMAL(18,2),
    diff_amount DECIMAL(18,2),
    status VARCHAR(255),
    created_at DATETIME(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE payment_rules (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_code VARCHAR(255),
    country VARCHAR(255),
    channel VARCHAR(255),
    payment_methods VARCHAR(255),
    active BOOLEAN NOT NULL,
    created_at DATETIME(6),
    updated_at DATETIME(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Common event entities. Do not infer tenant or event identities for existing rows.
ALTER TABLE consumed_events
    ADD COLUMN tenant_id VARCHAR(64) COLLATE utf8mb4_bin,
    ADD COLUMN event_fingerprint VARCHAR(64),
    ADD COLUMN aggregate_source VARCHAR(128),
    ADD COLUMN aggregate_id VARCHAR(128),
    ADD COLUMN aggregate_version BIGINT,
    ADD COLUMN processing_token VARCHAR(64),
    ADD COLUMN outcome VARCHAR(16),
    ADD INDEX idx_inbox_tenant_handler (tenant_id, handler_name),
    ADD INDEX idx_inbox_aggregate (aggregate_source, aggregate_id);

ALTER TABLE outbox_events
    ADD COLUMN event_id VARCHAR(64) COLLATE utf8mb4_bin,
    ADD COLUMN tenant_id VARCHAR(64) COLLATE utf8mb4_bin,
    ADD COLUMN source_service VARCHAR(128),
    ADD COLUMN trace_id VARCHAR(64),
    ADD COLUMN release_id VARCHAR(128),
    ADD COLUMN correlation_id VARCHAR(128),
    ADD COLUMN channel VARCHAR(64),
    ADD COLUMN store_code VARCHAR(64),
    ADD COLUMN biz_key VARCHAR(256),
    ADD COLUMN lease_token VARCHAR(64),
    ADD COLUMN lease_until DATETIME(3),
    ADD INDEX idx_outbox_event_id (event_id),
    ADD INDEX idx_outbox_tenant (tenant_id, source_service),
    ADD INDEX idx_outbox_lease (lease_token, lease_until);

CREATE TABLE inbox_aggregate_versions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    consumer_name VARCHAR(128) NOT NULL,
    aggregate_source VARCHAR(128) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    last_version BIGINT NOT NULL DEFAULT 0,
    last_event_id VARCHAR(64),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_inbox_aggregate_version (tenant_id, consumer_name, aggregate_source, aggregate_id),
    KEY idx_inbox_aggregate_consumer (tenant_id, consumer_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
