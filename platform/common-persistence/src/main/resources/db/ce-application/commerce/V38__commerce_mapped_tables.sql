-- Commerce mapped tables only, adapted from c7554361 V3/4/5/6/9/17.
-- Includes main order V7 and campaign V4/V5 columns and indexes.
-- No historical data import, inferred ownership or inventory writes.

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
  currency VARCHAR(3) NOT NULL,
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
  order_type VARCHAR(24) DEFAULT 'STANDARD',
  deposit_amount DECIMAL(12,2),
  deposit_paid BOOLEAN DEFAULT FALSE,
  final_amount DECIMAL(12,2),
  final_paid BOOLEAN DEFAULT FALSE,
  deposit_due_at DATETIME,
  final_due_at DATETIME,
  applied_campaign_no VARCHAR(32),
  KEY idx_order_type (order_type),
  UNIQUE KEY uk_order_no (order_no),
  KEY idx_customer (customer_id, created_at),
  KEY idx_status_created (status, created_at),
  KEY idx_store (store_code, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS order_items (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  line_id VARCHAR(255) NOT NULL,
  sku_id VARCHAR(64) NOT NULL,
  sku_name_snapshot VARCHAR(256),
  price_snapshot DECIMAL(18,2),
  qty INT NOT NULL,
  line_total DECIMAL(18,2),
  currency VARCHAR(3) NOT NULL,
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
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    biz_key VARCHAR(128) NOT NULL,
    order_id BIGINT NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    request_hash VARCHAR(64),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_oi_biz_key (biz_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS order_status_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    changed_by VARCHAR(64),
    reason VARCHAR(256),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_order_created (order_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Commerce-owned relational Product model; empty-table initialization, no inferred product/price data.
CREATE TABLE IF NOT EXISTS products (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sku VARCHAR(64) NOT NULL,
    name VARCHAR(256) NOT NULL,
    category VARCHAR(64),
    brand VARCHAR(64),
    price DECIMAL(18,2),
    description TEXT,
    tags VARCHAR(512),
    status VARCHAR(16),
    spu_id VARCHAR(64),
    attributes TEXT,
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_products_sku (sku),
    KEY idx_prod_category (category),
    KEY idx_prod_brand (brand),
    KEY idx_prod_status (status),
    KEY idx_prod_spu (spu_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Commerce Cart/CartItem entity schema. Empty initialization only; no inferred business data.
CREATE TABLE IF NOT EXISTS carts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    cart_no VARCHAR(32) NOT NULL,
    type VARCHAR(24),
    channel VARCHAR(16),
    sub_channel VARCHAR(32),
    store VARCHAR(64),
    boutique_code VARCHAR(32),
    created_by_sales_rep_id VARCHAR(32),
    customer_id VARCHAR(64),
    customer_external_id VARCHAR(64),
    guest BIT(1),
    master_cart_id VARCHAR(32),
    cart_status VARCHAR(24),
    currency VARCHAR(8),
    payment_id VARCHAR(64),
    payment_state VARCHAR(16),
    reservation_expiry_date DATETIME(3),
    order_reason VARCHAR(32),
    shipping_address VARCHAR(512),
    billing_address VARCHAR(512),
    invoice_type VARCHAR(16),
    total_amount VARCHAR(24),
    consents TEXT,
    comments TEXT,
    shipping_address_snapshot TEXT,
    billing_address_snapshot TEXT,
    edd_preference VARCHAR(64),
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_carts_cart_no (cart_no),
    KEY idx_cart_customer (customer_id),
    KEY idx_cart_master (master_cart_id),
    KEY idx_cart_status (cart_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS cart_items (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    cart_id BIGINT NOT NULL,
    line_id VARCHAR(32),
    sku_id VARCHAR(64),
    qty INT,
    transaction_type VARCHAR(24),
    line_status VARCHAR(16),
    master_cart_line_id VARCHAR(32),
    checkout_cart_line_id VARCHAR(32),
    reservation_expiry_date DATETIME(3),
    stock_hold_id VARCHAR(32),
    ndsk BIT(1),
    nstk BIT(1),
    parent_line_id VARCHAR(32),
    unit_price_amount VARCHAR(24),
    unit_price_currency VARCHAR(8),
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    KEY idx_ci_cart (cart_id),
    KEY idx_ci_sku (sku_id),
    KEY idx_ci_status (line_status),
    CONSTRAINT fk_cart_items_cart FOREIGN KEY (cart_id) REFERENCES carts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Commerce-owned customer entity schema, exported from current Hibernate metadata.
-- Empty-catalog contribution only: no inferred customer facts, consent, prices or legacy adoption.
CREATE TABLE IF NOT EXISTS customer_addresses (
    is_default BIT,
    latitude FLOAT(53),
    longitude FLOAT(53),
    created_at DATETIME(6),
    customer_id BIGINT NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    region_code VARCHAR(16),
    boutique_code VARCHAR(32),
    label VARCHAR(32),
    phone VARCHAR(32),
    city VARCHAR(64),
    district VARCHAR(64),
    local_first_name VARCHAR(64),
    local_last_name VARCHAR(64),
    pickup_location_ref VARCHAR(64),
    name VARCHAR(128),
    detail VARCHAR(256),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS customer_consents (
    granted BIT,
    created_at DATETIME(6),
    customer_id BIGINT NOT NULL,
    granted_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    channel VARCHAR(32),
    type VARCHAR(32),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS customer_pii_records (
    created_at DATETIME(6),
    customer_id BIGINT NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    retention_until DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    consent_version VARCHAR(16),
    customer_no VARCHAR(32) NOT NULL,
    email_hash VARCHAR(64),
    mobile_hash VARCHAR(64),
    vault_ref VARCHAR(128),
    email_encrypted VARCHAR(512),
    id_card_encrypted VARCHAR(512),
    mobile_encrypted VARCHAR(512),
    name_encrypted VARCHAR(512),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS customers (
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    gender VARCHAR(16),
    preferred_language VARCHAR(16),
    status VARCHAR(16),
    tier VARCHAR(16),
    customer_no VARCHAR(32) NOT NULL,
    mobile VARCHAR(32),
    email_hash VARCHAR(64),
    phone_hash VARCHAR(64),
    email VARCHAR(128),
    name VARCHAR(128),
    email_encrypted VARCHAR(256),
    mobile_encrypted VARCHAR(256),
    name_pinyin VARCHAR(256),
    password_hash VARCHAR(256),
    name_enc VARCHAR(512),
    phone_enc VARCHAR(512),
    tags VARCHAR(512),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS social_bindings (
    bound_at DATETIME(6),
    created_at DATETIME(6),
    customer_id BIGINT NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    channel VARCHAR(32),
    external_id VARCHAR(128),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_addr_customer on customer_addresses (customer_id);
CREATE INDEX idx_cons_customer on customer_consents (customer_id);
CREATE INDEX idx_cons_type on customer_consents (type);
ALTER TABLE customer_pii_records ADD CONSTRAINT uk_customer_pii_customer_id UNIQUE (customer_id);
CREATE INDEX idx_cust_email on customers (email);
CREATE INDEX idx_cust_mobile on customers (mobile);
CREATE INDEX idx_cust_tier on customers (tier);
ALTER TABLE customers ADD CONSTRAINT uk_customers_customer_no UNIQUE (customer_no);
ALTER TABLE customers ADD CONSTRAINT uk_customers_phone_hash UNIQUE (phone_hash);
CREATE INDEX idx_bind_customer on social_bindings (customer_id);
CREATE INDEX idx_bind_external on social_bindings (external_id);
ALTER TABLE customer_addresses ADD CONSTRAINT fk_customer_addresses_customer FOREIGN KEY (customer_id) REFERENCES customers (id);
ALTER TABLE customer_consents ADD CONSTRAINT fk_customer_consents_customer FOREIGN KEY (customer_id) REFERENCES customers (id);
ALTER TABLE social_bindings ADD CONSTRAINT fk_social_bindings_customer FOREIGN KEY (customer_id) REFERENCES customers (id);

-- Commerce physical model compatibility only; no business seeds or workflow/provider activation.
CREATE TABLE IF NOT EXISTS campaigns (
    discount_value DECIMAL(12,2),
    max_discount_amount DECIMAL(12,2),
    min_order_amount DECIMAL(12,2),
    per_customer_limit INTEGER,
    priority INTEGER NOT NULL,
    usage_count INTEGER NOT NULL,
    usage_limit INTEGER,
    created_at DATETIME(6),
    end_at DATETIME(6) NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    start_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    channel VARCHAR(16) NOT NULL,
    discount_type VARCHAR(16),
    status VARCHAR(16) NOT NULL,
    type VARCHAR(16) NOT NULL,
    campaign_no VARCHAR(32) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    applicable_categories TEXT,
    applicable_skus TEXT,
    pre_sale BOOLEAN NOT NULL DEFAULT FALSE,
    deposit_type VARCHAR(16),
    deposit_value DECIMAL(12,2),
    deposit_due_days INT,
    final_payment_due_days INT,
    eligibility_rules JSON,
    applicable_boutiques TEXT,
    review_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    KEY idx_pre_sale (pre_sale),
    KEY idx_review_status (review_status),
    cover_image VARCHAR(512) COMMENT '封面图 URL，供官网/小程序展示',
    share_title VARCHAR(128) COMMENT '社交分享标题',
    share_image VARCHAR(512) COMMENT '分享图 URL',
    share_desc VARCHAR(256) COMMENT '分享描述',
    tags TEXT COMMENT '活动展示标签 JSON，如 ["新品首发","限时"]',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '排序权重，越大越靠前',
    featured TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否首页推荐',
    display_status VARCHAR(16) NOT NULL DEFAULT 'VISIBLE' COMMENT '展示状态: VISIBLE/HIDDEN/SCHEDULED',
    view_count BIGINT NOT NULL DEFAULT 0 COMMENT '浏览量',
    enroll_count INT NOT NULL DEFAULT 0 COMMENT '报名人数/参与人数',
    enrollment_type VARCHAR(16) DEFAULT 'NONE' COMMENT '报名方式: NONE/REGISTER/RESERVE/CLAIM',
    enrollment_start_at DATETIME(3) COMMENT '报名开始时间',
    enrollment_end_at DATETIME(3) COMMENT '报名截止时间',
    cms_page_url VARCHAR(512) COMMENT 'CMS 活动页面链接',
    INDEX idx_featured_sort (featured, sort_order),
    INDEX idx_display_status (display_status),
    INDEX idx_tags (tags(100)),
    customer_segments TEXT,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE campaigns ADD CONSTRAINT uk_campaigns_campaign_no UNIQUE (campaign_no);

-- Current Commerce entity compatibility only; no seeds, definition approval or external action.
-- CE projection/receipt storage; OMS remains reservation/allocation/fulfilment authority.
CREATE TABLE IF NOT EXISTS stock (
    available INTEGER NOT NULL,
    confirmed INTEGER NOT NULL,
    reserved INTEGER NOT NULL,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    channel_id VARCHAR(255) NOT NULL,
    sku_id VARCHAR(255) NOT NULL,
    warehouse_code VARCHAR(255),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS reservations (
    quantity INTEGER NOT NULL,
    created_at DATETIME(6),
    expire_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    reservation_no VARCHAR(32) NOT NULL,
    source VARCHAR(32),
    order_id VARCHAR(64),
    sku VARCHAR(64) NOT NULL,
    reason VARCHAR(256),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_res_sku ON reservations (sku);

CREATE INDEX idx_res_status ON reservations (status);

ALTER TABLE reservations ADD CONSTRAINT uk_reservations_reservation_no UNIQUE (reservation_no);

CREATE TABLE IF NOT EXISTS back_in_stock_registrations (
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    channel VARCHAR(32),
    customer_external_id VARCHAR(64),
    sku VARCHAR(64) NOT NULL,
    email VARCHAR(128),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS campaign_ownership (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    campaign_id BIGINT NOT NULL UNIQUE,
    campaign_code VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS inventory_ownership (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservation_id BIGINT NOT NULL UNIQUE,
    sku VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    warehouse_id VARCHAR(64),
    reserved_quantity INT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Legacy order receipt mapping only. No claims or ownership inferred from this table.
CREATE TABLE IF NOT EXISTS scoped_command_receipts (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    command_id VARCHAR(64) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    command_type VARCHAR(64) NOT NULL,
    operator_id VARCHAR(64),
    result VARCHAR(16),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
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
