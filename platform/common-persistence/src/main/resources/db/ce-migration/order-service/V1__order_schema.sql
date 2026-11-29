-- Canonical Order fixture: empty DB or exact V1 with an EMPTY legacy idempotency table.
-- Existing orders/items, monetary values, versions and external references are retained.
CREATE TABLE ce_schema_owner (
    singleton_id TINYINT NOT NULL PRIMARY KEY,
    owner VARCHAR(64) NOT NULL
) ENGINE=InnoDB;
INSERT INTO ce_schema_owner (singleton_id, owner) VALUES (1, 'order-service');

CREATE TABLE IF NOT EXISTS orders (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_no VARCHAR(32) NOT NULL,
  external_order_number VARCHAR(64),
  channel VARCHAR(16) NOT NULL,
  store_code VARCHAR(32),
  boutique_code VARCHAR(32),
  customer_id BIGINT,
  customer_external_id VARCHAR(64),
  sales_rep_legacy_id VARCHAR(64),
  guest TINYINT(1) DEFAULT 0,
  corporate_order TINYINT(1) DEFAULT 0,
  corporate_fields JSON,
  status VARCHAR(24) NOT NULL,
  saga_id VARCHAR(64),
  draft_order TINYINT(1) DEFAULT 0,
  draft_step VARCHAR(32),
  pos_id VARCHAR(32),
  ecom_manager_decision VARCHAR(16),
  ecom_manager_first_name VARCHAR(64),
  ecom_manager_last_name VARCHAR(64),
  ecom_manager_email VARCHAR(128),
  ecom_manager_comment VARCHAR(512),
  ecom_manager_validation_date DATETIME(3),
  risk_decision VARCHAR(16),
  risk_reviewer VARCHAR(64),
  risk_review_at DATETIME(3),
  total_amount DECIMAL(18,2) NOT NULL,
  currency CHAR(3) NOT NULL,
  shipping_address JSON,
  billing_address JSON,
  estimated_delivery_date DATE,
  requested_delivery_date DATE,
  requested_delivery_time_slot VARCHAR(32),
  shipping_eta_agreed INT,
  shipping_location_agreed VARCHAR(32),
  invoices JSON,
  previous_order_number VARCHAR(32),
  return_number VARCHAR(32),
  replacement_of BIGINT,
  new_order_numbers JSON,
  oms_id VARCHAR(64),
  legacy_number VARCHAR(64),
  legacy_creation_date DATETIME(3),
  block_picking TINYINT(1) DEFAULT 0,
  pay_expire_at DATETIME(3),
  source_system VARCHAR(32),
  version BIGINT NOT NULL DEFAULT 0,
  is_deleted TINYINT(1) DEFAULT 0,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_order_no (order_no),
  KEY idx_customer (customer_id, created_at),
  KEY idx_status_created (status, created_at),
  KEY idx_store (store_code, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS order_items (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  line_id INT NOT NULL,
  sku_id VARCHAR(64) NOT NULL,
  sku_name_snapshot VARCHAR(256),
  price_snapshot DECIMAL(18,2),
  qty INT NOT NULL,
  line_total DECIMAL(18,2),
  currency CHAR(3),
  transaction_type VARCHAR(24) DEFAULT 'Standard',
  serial_number VARCHAR(64),
  batch_number VARCHAR(64),
  stock_hold_id VARCHAR(64),
  ndsk TINYINT(1),
  nstk TINYINT(1),
  ndsk_lead_time INT,
  master_cart_line_id VARCHAR(64),
  new_order_number VARCHAR(32),
  tax_details VARCHAR(512),
  version BIGINT NOT NULL DEFAULT 0,
  created_at DATETIME(3),
  updated_at DATETIME(3),
  KEY idx_order (order_id),
  KEY idx_sku (sku_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS order_idempotency (
  biz_key VARCHAR(128) PRIMARY KEY,
  order_id BIGINT NOT NULL,
  created_at DATETIME(3)
) ENGINE=InnoDB;

-- Current String mappings require VARCHAR. Preflight permits only unambiguous 3-letter values.
ALTER TABLE orders MODIFY COLUMN currency VARCHAR(3) NOT NULL;
ALTER TABLE order_items MODIFY COLUMN currency VARCHAR(3) NOT NULL;

-- Empty-table-only transition: there are no historical replay hashes/times to invent.
ALTER TABLE order_idempotency
    DROP PRIMARY KEY,
    ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY FIRST,
    ADD COLUMN order_no VARCHAR(32) NOT NULL AFTER order_id,
    ADD COLUMN request_hash VARCHAR(64),
    MODIFY COLUMN created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    ADD UNIQUE KEY uk_oi_biz_key (biz_key),
    ADD KEY idx_oi_biz_key (biz_key);

-- R1-201: Order domain V3 tables
-- DO NOT REWRITE: Use expand-contract for future changes.

-- order_item_services: per-line services (SFY, ENGRAVING, STRAP, GIFT_WRAP, CASE, REFILL)
CREATE TABLE IF NOT EXISTS order_item_services (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_item_id BIGINT NOT NULL,
    service_type VARCHAR(32) NOT NULL,
    service_code VARCHAR(32),
    attributes JSON,
    price DECIMAL(18,2),
    currency CHAR(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_order_item (order_item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- order_payments: payment splits per order
CREATE TABLE IF NOT EXISTS order_payments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    payment_id BIGINT,
    payment_no VARCHAR(32),
    amount DECIMAL(18,2) NOT NULL,
    currency CHAR(3) NOT NULL,
    status VARCHAR(24) NOT NULL,
    method VARCHAR(32),
    paid_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- order_status_history: audit trail of status changes
CREATE TABLE IF NOT EXISTS order_status_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    from_status VARCHAR(24),
    to_status VARCHAR(24) NOT NULL,
    changed_by VARCHAR(64),
    change_reason VARCHAR(256),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_order_created (order_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- order_edits: staged edits before apply
CREATE TABLE IF NOT EXISTS order_edits (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    edit_no VARCHAR(32) NOT NULL UNIQUE,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    staged_changes JSON NOT NULL,
    comment VARCHAR(512),
    created_by VARCHAR(64),
    applied_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- order_comments: internal/external comments
CREATE TABLE IF NOT EXISTS order_comments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    comment_type VARCHAR(16) NOT NULL DEFAULT 'INTERNAL',
    content TEXT NOT NULL,
    created_by VARCHAR(64),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;


-- Outbox pattern: reliable event publishing
CREATE TABLE IF NOT EXISTS outbox_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload TEXT NOT NULL,
    destination VARCHAR(128),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    processed_at DATETIME(3),
    event_version VARCHAR(16) DEFAULT '1.0',
    aggregate_version BIGINT,
    trace_id VARCHAR(64),
    KEY idx_unprocessed (processed_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Idempotent event consumption deduplication
CREATE TABLE IF NOT EXISTS consumed_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) NOT NULL UNIQUE,
    event_type VARCHAR(128) NOT NULL,
    handler_name VARCHAR(128) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_event_id (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Dead letter queue for failed event processing
CREATE TABLE IF NOT EXISTS dead_letter_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload TEXT,
    error_message VARCHAR(2048),
    stack_trace TEXT,
    retry_count INT DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    resolved_at DATETIME(3),
    KEY idx_unresolved (resolved_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- B1-B Idempotency records (R1-313)
CREATE TABLE IF NOT EXISTS idempotency_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    idempotency_key VARCHAR(64) NOT NULL UNIQUE,
    business_key VARCHAR(256),
    request_fingerprint VARCHAR(512),
    response_payload TEXT,
    response_status INT,
    ttl_minutes INT NOT NULL DEFAULT 1440,
    in_flight BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3) NOT NULL,
    KEY idx_idem_key (idempotency_key),
    KEY idx_idem_created (created_at),
    KEY idx_idem_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
