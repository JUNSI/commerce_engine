-- Align standalone Inventory with the shared Commerce Stock mapping without copying or resetting quantities.
-- Preserve the old reservation_log verbatim. Its numeric order references cannot
-- be used to manufacture trusted order numbers or live reservation commands.
ALTER TABLE stock
    RENAME COLUMN quantity_available TO available,
    RENAME COLUMN quantity_reserved TO reserved,
    ADD COLUMN warehouse_code VARCHAR(255),
    ADD COLUMN confirmed INT NOT NULL DEFAULT 0;

CREATE TABLE reservations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservation_no VARCHAR(32) NOT NULL,
    sku VARCHAR(64) NOT NULL,
    quantity INT NOT NULL,
    source VARCHAR(32),
    order_id VARCHAR(64),
    status VARCHAR(16) NOT NULL,
    expire_at DATETIME(6),
    reason VARCHAR(256),
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    UNIQUE KEY uk_reservation_no (reservation_no),
    INDEX idx_res_sku (sku),
    INDEX idx_res_status (status, expire_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE back_in_stock_registrations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    sku VARCHAR(64) NOT NULL,
    customer_external_id VARCHAR(64),
    email VARCHAR(128),
    status VARCHAR(16) NOT NULL,
    channel VARCHAR(32),
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    INDEX idx_registration_sku_status (sku, status),
    INDEX idx_registration_customer (customer_external_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

-- Ownership requires a verified assignment. Do not create a default tenant for old reservations.
CREATE TABLE inventory_ownership (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservation_id BIGINT NOT NULL,
    sku VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    warehouse_id VARCHAR(64),
    reserved_quantity INT NOT NULL,
    created_at DATETIME(6),
    UNIQUE KEY uk_inventory_ownership_reservation (reservation_id),
    INDEX idx_inventory_ownership_tenant (tenant_id, sku)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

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
