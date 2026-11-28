-- Admin BFF Service: All entity tables for production-ready console
-- Created: 2026-11-27

-- ============================================
-- SC: Configuration Governance
-- ============================================

CREATE TABLE IF NOT EXISTS feature_flags (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  flag_key VARCHAR(128) NOT NULL UNIQUE,
  name VARCHAR(256) NOT NULL,
  enabled TINYINT(1) NOT NULL DEFAULT 0,
  gray_scale_percent INT DEFAULT 0,
  white_list VARCHAR(512),
  description VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_enabled (enabled)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS config_entries (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  config_key VARCHAR(128) NOT NULL UNIQUE,
  config_value VARCHAR(1024) NOT NULL,
  scope VARCHAR(64),
  description VARCHAR(512),
  version INT NOT NULL DEFAULT 1,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_scope (scope)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS compliance_rules (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  rule_type VARCHAR(32) NOT NULL,
  name VARCHAR(256) NOT NULL,
  condition_expr VARCHAR(1024),
  action VARCHAR(256),
  active TINYINT(1) NOT NULL DEFAULT 1,
  gray_scale TINYINT(1) NOT NULL DEFAULT 0,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_active (active),
  KEY idx_rule_type (rule_type)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS referentials (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  category VARCHAR(64) NOT NULL,
  code VARCHAR(64) NOT NULL,
  value VARCHAR(256) NOT NULL,
  locale VARCHAR(8) DEFAULT 'zh',
  sort_order INT DEFAULT 0,
  active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_category_code_locale (category, code, locale),
  KEY idx_category (category),
  KEY idx_active (active)
) ENGINE=InnoDB;

-- ============================================
-- SC: RBAC
-- ============================================

CREATE TABLE IF NOT EXISTS roles (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  role_code VARCHAR(64) NOT NULL UNIQUE,
  role_name VARCHAR(128) NOT NULL,
  description VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS permissions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  perm_code VARCHAR(128) NOT NULL UNIQUE,
  perm_name VARCHAR(256) NOT NULL,
  module VARCHAR(64),
  description VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS role_permissions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  role_id BIGINT NOT NULL,
  permission_id BIGINT NOT NULL,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_role_perm (role_id, permission_id),
  KEY idx_permission_id (permission_id)
) ENGINE=InnoDB;

-- ============================================
-- SC: Approval & WorkItem
-- ============================================

CREATE TABLE IF NOT EXISTS approvals (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  approval_no VARCHAR(64) NOT NULL UNIQUE,
  type VARCHAR(32) NOT NULL,
  target_type VARCHAR(32) NOT NULL,
  target_no VARCHAR(64) NOT NULL,
  requester VARCHAR(64) NOT NULL,
  approver VARCHAR(64),
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  requested_at DATETIME(3),
  approved_at DATETIME(3),
  comment VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_status (status),
  KEY idx_target (target_type, target_no),
  KEY idx_requester (requester)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS approval_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  approval_id BIGINT NOT NULL,
  from_status VARCHAR(32) NOT NULL,
  to_status VARCHAR(32) NOT NULL,
  operator VARCHAR(64) NOT NULL,
  operator_role VARCHAR(32),
  comment VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  KEY idx_approval_id (approval_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS work_items (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  work_id VARCHAR(64) NOT NULL UNIQUE,
  resource_type VARCHAR(32) NOT NULL,
  resource_id VARCHAR(64) NOT NULL,
  action_type VARCHAR(32) NOT NULL,
  sla_deadline DATETIME(3),
  priority VARCHAR(8) NOT NULL DEFAULT 'medium',
  assignee VARCHAR(64),
  lock_holder VARCHAR(64),
  lock_expired_at DATETIME(3),
  status VARCHAR(16) NOT NULL DEFAULT 'pending',
  required_roles VARCHAR(256),
  title VARCHAR(256) NOT NULL,
  description VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_status (status),
  KEY idx_assignee (assignee),
  KEY idx_resource (resource_type, resource_id),
  KEY idx_sla_deadline (sla_deadline)
) ENGINE=InnoDB;

-- ============================================
-- OC: Order & Payment
-- ============================================

CREATE TABLE IF NOT EXISTS orders (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_no VARCHAR(64) NOT NULL UNIQUE,
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  customer_id BIGINT,
  total_amount DECIMAL(19,4),
  currency VARCHAR(8) DEFAULT 'CNY',
  channel VARCHAR(32),
  cancel_reason VARCHAR(512),
  risk_decision VARCHAR(32),
  risk_reason VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_status (status),
  KEY idx_customer (customer_id),
  KEY idx_order_no (order_no)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS order_items (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  sku VARCHAR(64) NOT NULL,
  name VARCHAR(256),
  quantity INT NOT NULL DEFAULT 1,
  unit_price DECIMAL(19,4),
  line_total DECIMAL(19,4),
  currency VARCHAR(8),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  KEY idx_order_id (order_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS order_status_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  from_status VARCHAR(32),
  to_status VARCHAR(32) NOT NULL,
  changed_by VARCHAR(64),
  reason VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  KEY idx_order_id (order_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS payments (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  payment_no VARCHAR(64) NOT NULL UNIQUE,
  order_no VARCHAR(64) NOT NULL,
  amount DECIMAL(19,4),
  currency VARCHAR(8) DEFAULT 'CNY',
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  payment_method VARCHAR(32),
  paid_at DATETIME(3),
  third_party_tx_id VARCHAR(128),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_order_no (order_no),
  KEY idx_status (status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS payment_transactions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  tx_no VARCHAR(64) NOT NULL UNIQUE,
  payment_id BIGINT NOT NULL,
  type VARCHAR(32),
  status VARCHAR(32),
  amount DECIMAL(19,4),
  currency VARCHAR(8),
  gateway_response VARCHAR(1024),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  KEY idx_payment_id (payment_id)
) ENGINE=InnoDB;

-- ============================================
-- OC: Inventory
-- ============================================

CREATE TABLE IF NOT EXISTS stocks (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  sku VARCHAR(64) NOT NULL,
  warehouse_code VARCHAR(32) NOT NULL,
  available_qty INT DEFAULT 0,
  reserved_qty INT DEFAULT 0,
  locked_qty INT DEFAULT 0,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_sku_warehouse (sku, warehouse_code),
  KEY idx_sku (sku)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reservations (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  reservation_no VARCHAR(64) NOT NULL UNIQUE,
  order_no VARCHAR(64) NOT NULL,
  sku VARCHAR(64) NOT NULL,
  quantity INT NOT NULL DEFAULT 1,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  warehouse_code VARCHAR(32),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_order_no (order_no),
  KEY idx_status (status)
) ENGINE=InnoDB;

-- ============================================
-- OC: Store, Campaign, Product, Customer
-- ============================================

CREATE TABLE IF NOT EXISTS stores (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  boutique_code VARCHAR(32) NOT NULL UNIQUE,
  sem_code VARCHAR(32),
  crm_code VARCHAR(32),
  name VARCHAR(256) NOT NULL,
  country VARCHAR(8),
  city VARCHAR(64),
  address VARCHAR(512),
  pickup TINYINT(1) DEFAULT 0,
  bsaod TINYINT(1) DEFAULT 0,
  services VARCHAR(256),
  assortments VARCHAR(256),
  geo_lat DECIMAL(10,6),
  geo_lng DECIMAL(10,6),
  lead_time INT DEFAULT 0,
  active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_country (country),
  KEY idx_active (active)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS campaigns (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  code VARCHAR(64) NOT NULL UNIQUE,
  name VARCHAR(256) NOT NULL,
  type VARCHAR(32),
  value INT,
  status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
  start_at VARCHAR(20),
  end_at VARCHAR(20),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_status (status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS products (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  sku VARCHAR(64) NOT NULL UNIQUE,
  name VARCHAR(256) NOT NULL,
  category VARCHAR(64),
  price INT,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_category (category),
  KEY idx_status (status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS customers (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  customer_no VARCHAR(32) NOT NULL UNIQUE,
  name VARCHAR(128) NOT NULL,
  phone VARCHAR(32),
  email VARCHAR(128),
  tier VARCHAR(32) DEFAULT 'STANDARD',
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  store_code VARCHAR(32),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_tier (tier),
  KEY idx_status (status),
  KEY idx_store (store_code)
) ENGINE=InnoDB;

-- ============================================
-- OC: Care Ticket
-- ============================================

CREATE TABLE IF NOT EXISTS care_tickets (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  ticket_no VARCHAR(64) NOT NULL UNIQUE,
  order_no VARCHAR(64),
  customer_id BIGINT,
  type VARCHAR(32),
  status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
  priority VARCHAR(16) DEFAULT 'MEDIUM',
  subject VARCHAR(256),
  description TEXT,
  assigned_to VARCHAR(64),
  return_reason VARCHAR(512),
  refund_status VARCHAR(32),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_status (status),
  KEY idx_customer (customer_id),
  KEY idx_order_no (order_no)
) ENGINE=InnoDB;

-- ============================================
-- OC: Reconciliation
-- ============================================

CREATE TABLE IF NOT EXISTS reconciliation_records (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  reconciliation_no VARCHAR(64) NOT NULL UNIQUE,
  channel VARCHAR(32),
  adapter_vendor VARCHAR(32),
  order_no VARCHAR(64),
  payment_no VARCHAR(64),
  platform_amount DECIMAL(19,4),
  channel_amount DECIMAL(19,4),
  diff_amount DECIMAL(19,4),
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  confirmed_by VARCHAR(64),
  confirmed_at DATETIME(3),
  adjusted_by VARCHAR(64),
  adjusted_at DATETIME(3),
  closed_by VARCHAR(64),
  closed_at DATETIME(3),
  remark VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_status (status),
  KEY idx_order_no (order_no),
  KEY idx_payment_no (payment_no)
) ENGINE=InnoDB;

-- ============================================
-- Saga Orchestrator (local BFF mirror)
-- ============================================

CREATE TABLE IF NOT EXISTS saga_instances (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  saga_type VARCHAR(64) NOT NULL,
  saga_name VARCHAR(128),
  order_no VARCHAR(64),
  status VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
  current_step VARCHAR(128),
  current_step_index INT DEFAULT 0,
  started_at DATETIME(3),
  completed_at DATETIME(3),
  error_message VARCHAR(1024),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_saga_type (saga_type),
  KEY idx_status (status),
  KEY idx_order_no (order_no)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS saga_step_logs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  saga_instance_id BIGINT NOT NULL,
  step_name VARCHAR(128),
  step_type VARCHAR(32),
  status VARCHAR(32),
  input_data VARCHAR(2048),
  output_data VARCHAR(2048),
  error_message VARCHAR(1024),
  sequence INT DEFAULT 0,
  started_at DATETIME(3),
  completed_at DATETIME(3),
  KEY idx_saga_instance (saga_instance_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS saga_definitions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  saga_type VARCHAR(64) NOT NULL UNIQUE,
  saga_name VARCHAR(128),
  description VARCHAR(512),
  yaml_content TEXT,
  trigger_events VARCHAR(256),
  key_field VARCHAR(64),
  version INT DEFAULT 1,
  active TINYINT(1) DEFAULT 1,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_active (active)
) ENGINE=InnoDB;

-- ============================================
-- Import / Export
-- ============================================

CREATE TABLE IF NOT EXISTS import_export_jobs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  job_no VARCHAR(64) NOT NULL UNIQUE,
  job_type VARCHAR(32) NOT NULL,
  entity_type VARCHAR(64) NOT NULL,
  name VARCHAR(256) NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  total_records INT DEFAULT 0,
  success_records INT DEFAULT 0,
  fail_records INT DEFAULT 0,
  error_log VARCHAR(4000),
  file_url VARCHAR(512),
  created_by VARCHAR(64),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  completed_at DATETIME(3),
  KEY idx_status (status),
  KEY idx_entity_type (entity_type)
) ENGINE=InnoDB;
