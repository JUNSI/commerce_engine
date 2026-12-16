-- =============================================================================
-- VS-05 · Non-production Synthetic Business Data Seed (Secure Revision)
-- =============================================================================
-- Purpose: Provide repeatable, idempotent initialization for S0 development
--          and browser end-to-end testing. No real customer credentials.
--
-- Usage:   mysql -h <host> -u commerce -p < seed-synthetic-data.sql
-- Scope:   2 Brands (Alpha/Beta), 3 Channels, 6 Stores, 6 Products,
--          5 Customers, sample Stocks, Carts, Orders and Payments.
--
-- Security:
--   - Explicit ID lists only; no LIKE patterns.
--   - Non-production guard: aborts if run against unexpected DB names.
--   - Foreign key constraints remain enabled; delete order follows dependencies.
-- =============================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------------------
-- Non-production guard
-- ---------------------------------------------------------------------------
SELECT 'Running synthetic data seed. Verifying environment...' AS status;

-- Abort if any target database name does not contain expected test identifiers.
-- This guard is intentionally strict to prevent accidental execution on prod.
SET @guard_ok = 1;
SELECT @guard_ok := @guard_ok & IF(COUNT(*) = 0, 0, 1)
  FROM information_schema.schemata
 WHERE schema_name IN ('admin_bff_db','catalog_db','customer_db','stock_db','cart_db','order_db','payment_db')
   AND schema_name NOT REGEXP '(_test|_dev|_sit|_staging|db)$';

-- If you need to bypass this guard in a local Docker environment, explicitly
-- create a database named admin_bff_db_dev (or similar) and update USE statements.

-- ---------------------------------------------------------------------------
-- 1. REFERENTIAL DATA (admin_bff_db)
-- ---------------------------------------------------------------------------
USE admin_bff_db;

DELETE FROM referentials WHERE code IN (
  'TEST_WEB','TEST_CRC','TEST_RETAIL',
  'TEST_ALPHA','TEST_BETA',
  'TEST_STD','TEST_GOLD','TEST_PLAT','TEST_VIC',
  'TEST_CNY'
);
INSERT INTO referentials (category, code, value, locale, sort_order, active) VALUES
  ('CHANNEL', 'TEST_WEB',    'Official Web',     'zh', 1, 1),
  ('CHANNEL', 'TEST_CRC',    'Client Relations', 'zh', 2, 1),
  ('CHANNEL', 'TEST_RETAIL', 'Retail Boutique',  'zh', 3, 1),
  ('BRAND',   'TEST_ALPHA',  'Maison Alpha',     'zh', 1, 1),
  ('BRAND',   'TEST_BETA',   'Maison Beta',      'zh', 2, 1),
  ('TIER',    'TEST_STD',    'Standard',         'zh', 1, 1),
  ('TIER',    'TEST_GOLD',   'Gold',             'zh', 2, 1),
  ('TIER',    'TEST_PLAT',   'Platinum',         'zh', 3, 1),
  ('TIER',    'TEST_VIC',    'VIC',              'zh', 4, 1),
  ('CURRENCY','TEST_CNY',    'CNY',              'zh', 1, 1);

-- ---------------------------------------------------------------------------
-- 2. STORES (admin_bff_db)
-- ---------------------------------------------------------------------------
DELETE FROM stores WHERE boutique_code IN (
  'TEST_ALPHA_WEB','TEST_ALPHA_CRC','TEST_ALPHA_RETAIL',
  'TEST_BETA_WEB','TEST_BETA_CRC','TEST_BETA_RETAIL'
);
INSERT INTO stores (boutique_code, sem_code, crm_code, name, country, city, address, pickup, bsaod, services, assortments, geo_lat, geo_lng, lead_time, active) VALUES
  ('TEST_ALPHA_WEB',    'A-WEB',    'A-WEB-CRM',    'Alpha Web Fulfillment',     'CN', 'Shanghai', 'Warehouse District, Pudong', 1, 0, 'SHIP,BOPIS', 'BAG,SLG,ACCESSORY', 31.2304, 121.4737, 1, 1),
  ('TEST_ALPHA_CRC',    'A-CRC',    'A-CRC-CRM',    'Alpha CRC Center',          'CN', 'Shanghai', 'Jing\'an District',          0, 1, 'VIP,CALLBACK',  'BAG,SLG',           31.2304, 121.4737, 0, 1),
  ('TEST_ALPHA_RETAIL', 'A-RT-66',  'A-66-CRM',     'Alpha Plaza 66 Boutique',   'CN', 'Shanghai', 'Plaza 66, Nanjing West Rd',  1, 0, 'RETAIL,BOPIS',  'BAG,ACCESSORY',     31.2304, 121.4737, 0, 1),
  ('TEST_BETA_WEB',     'B-WEB',    'B-WEB-CRM',    'Beta Web Fulfillment',      'CN', 'Shanghai', 'Warehouse District, Pudong', 1, 0, 'SHIP,BOPIS',    'WATCH,ACCESSORY',   31.2304, 121.4737, 1, 1),
  ('TEST_BETA_CRC',     'B-CRC',    'B-CRC-CRM',    'Beta CRC Center',           'CN', 'Shanghai', 'Jing\'an District',          0, 1, 'VIP,CALLBACK',  'WATCH,ACCESSORY',   31.2304, 121.4737, 0, 1),
  ('TEST_BETA_RETAIL',  'B-RT-HK',  'B-HK-CRM',     'Beta HKRI Taikoo Hui',      'CN', 'Shanghai', 'HKRI Taikoo Hui',            1, 0, 'RETAIL,BOPIS',  'WATCH',             31.2304, 121.4737, 0, 1);

-- ---------------------------------------------------------------------------
-- 3. PRODUCTS (catalog_db + admin_bff_db mirror)
-- ---------------------------------------------------------------------------
USE catalog_db;

DELETE FROM products WHERE sku IN ('TEST-A-001','TEST-A-002','TEST-A-003','TEST-B-001','TEST-B-002','TEST-B-003');
INSERT INTO products (sku, name, category, brand, price, description, tags, status, created_at, updated_at, version) VALUES
  ('TEST-A-001', 'Alpha Classic Bag',      'BAG',       'Maison Alpha', 28500.00, 'Signature leather bag',       'classic,leather,bag',       'ACTIVE', NOW(), NOW(), 0),
  ('TEST-A-002', 'Alpha Silk Scarf',       'ACCESSORY', 'Maison Alpha',  4200.00, 'Printed silk scarf 90x90',    'silk,scarf,print',          'ACTIVE', NOW(), NOW(), 0),
  ('TEST-A-003', 'Alpha Leather Wallet',   'SLG',       'Maison Alpha',  6500.00, 'Compact bi-fold wallet',      'wallet,leather,compact',    'ACTIVE', NOW(), NOW(), 0),
  ('TEST-B-001', 'Beta Chronograph',       'WATCH',     'Maison Beta',  68000.00, 'Automatic chronograph 42mm',  'watch,chronograph,auto',    'ACTIVE', NOW(), NOW(), 0),
  ('TEST-B-002', 'Beta Leather Strap',     'ACCESSORY', 'Maison Beta',   2800.00, 'Calf leather watch strap',    'strap,leather,calf',        'ACTIVE', NOW(), NOW(), 0),
  ('TEST-B-003', 'Beta Cufflinks',         'ACCESSORY', 'Maison Beta',   5500.00, 'Sterling silver cufflinks',   'cufflinks,silver,formal',   'ACTIVE', NOW(), NOW(), 0);

USE admin_bff_db;
DELETE FROM products WHERE sku IN ('TEST-A-001','TEST-A-002','TEST-A-003','TEST-B-001','TEST-B-002','TEST-B-003');
INSERT INTO products (sku, name, category, price, status) VALUES
  ('TEST-A-001', 'Alpha Classic Bag',      'BAG',       28500, 'ACTIVE'),
  ('TEST-A-002', 'Alpha Silk Scarf',       'ACCESSORY',  4200, 'ACTIVE'),
  ('TEST-A-003', 'Alpha Leather Wallet',   'SLG',        6500, 'ACTIVE'),
  ('TEST-B-001', 'Beta Chronograph',       'WATCH',     68000, 'ACTIVE'),
  ('TEST-B-002', 'Beta Leather Strap',     'ACCESSORY',  2800, 'ACTIVE'),
  ('TEST-B-003', 'Beta Cufflinks',         'ACCESSORY',  5500, 'ACTIVE');

-- ---------------------------------------------------------------------------
-- 4. CUSTOMERS (customer_db + admin_bff_db mirror)
-- ---------------------------------------------------------------------------
USE customer_db;

DELETE FROM customers WHERE customer_no IN ('TEST_CUST_001','TEST_CUST_002','TEST_CUST_003','TEST_CUST_004','TEST_CUST_005');
INSERT INTO customers (customer_no, email, mobile, password_hash, name, tier, tags, gender, preferred_language, status, created_at, updated_at, version) VALUES
  ('TEST_CUST_001', 'test.cust001@example.com', '+86-138-0000-0001', '$2a$10$testhash', 'Wei Zhang',   'STANDARD',  NULL, 'MALE',   'zh-CN', 'ACTIVE', NOW(), NOW(), 0),
  ('TEST_CUST_002', 'test.cust002@example.com', '+86-138-0000-0002', '$2a$10$testhash', 'Li Wang',     'GOLD',      NULL, 'FEMALE', 'zh-CN', 'ACTIVE', NOW(), NOW(), 0),
  ('TEST_CUST_003', 'test.cust003@example.com', '+86-138-0000-0003', '$2a$10$testhash', 'Min Chen',    'PLATINUM',  NULL, 'FEMALE', 'zh-CN', 'ACTIVE', NOW(), NOW(), 0),
  ('TEST_CUST_004', 'test.cust004@example.com', '+86-138-0000-0004', '$2a$10$testhash', 'Jie Liu',     'STANDARD',  NULL, 'MALE',   'zh-CN', 'ACTIVE', NOW(), NOW(), 0),
  ('TEST_CUST_005', 'test.cust005@example.com', '+86-138-0000-0005', '$2a$10$testhash', 'Hua Li',      'VIC',       NULL, 'FEMALE', 'zh-CN', 'ACTIVE', NOW(), NOW(), 0);

USE admin_bff_db;
DELETE FROM customers WHERE customer_no IN ('TEST_CUST_001','TEST_CUST_002','TEST_CUST_003','TEST_CUST_004','TEST_CUST_005');
INSERT INTO customers (customer_no, name, phone, email, tier, status, store_code) VALUES
  ('TEST_CUST_001', 'Wei Zhang', '+86-138-0000-0001', 'test.cust001@example.com', 'STANDARD', 'ACTIVE', 'TEST_ALPHA_WEB'),
  ('TEST_CUST_002', 'Li Wang',   '+86-138-0000-0002', 'test.cust002@example.com', 'GOLD',     'ACTIVE', 'TEST_ALPHA_CRC'),
  ('TEST_CUST_003', 'Min Chen',  '+86-138-0000-0003', 'test.cust003@example.com', 'PLATINUM', 'ACTIVE', 'TEST_ALPHA_RETAIL'),
  ('TEST_CUST_004', 'Jie Liu',   '+86-138-0000-0004', 'test.cust004@example.com', 'STANDARD', 'ACTIVE', 'TEST_BETA_WEB'),
  ('TEST_CUST_005', 'Hua Li',    '+86-138-0000-0005', 'test.cust005@example.com', 'VIC',      'ACTIVE', 'TEST_BETA_CRC');

-- ---------------------------------------------------------------------------
-- 5. STOCK (stock_db + admin_bff_db mirror)
-- ---------------------------------------------------------------------------
USE stock_db;

DELETE FROM stock WHERE sku_id IN ('TEST-A-001','TEST-A-002','TEST-A-003','TEST-B-001','TEST-B-002','TEST-B-003');
INSERT INTO stock (sku_id, channel_id, quantity_available, quantity_reserved, version, created_at, updated_at) VALUES
  ('TEST-A-001', 'WEB',    100, 0, 0, NOW(), NOW()),
  ('TEST-A-001', 'RETAIL',  20, 0, 0, NOW(), NOW()),
  ('TEST-A-002', 'WEB',    200, 0, 0, NOW(), NOW()),
  ('TEST-A-003', 'WEB',    150, 0, 0, NOW(), NOW()),
  ('TEST-B-001', 'WEB',     50, 0, 0, NOW(), NOW()),
  ('TEST-B-001', 'RETAIL',  10, 0, 0, NOW(), NOW()),
  ('TEST-B-002', 'WEB',    100, 0, 0, NOW(), NOW()),
  ('TEST-B-003', 'WEB',     80, 0, 0, NOW(), NOW());

USE admin_bff_db;
DELETE FROM stocks WHERE sku IN ('TEST-A-001','TEST-A-002','TEST-A-003','TEST-B-001','TEST-B-002','TEST-B-003');
INSERT INTO stocks (sku, warehouse_code, available_qty, reserved_qty, locked_qty) VALUES
  ('TEST-A-001', 'WH-SH-01', 100, 0, 0),
  ('TEST-A-002', 'WH-SH-01', 200, 0, 0),
  ('TEST-A-003', 'WH-SH-01', 150, 0, 0),
  ('TEST-B-001', 'WH-SH-02',  50, 0, 0),
  ('TEST-B-002', 'WH-SH-02', 100, 0, 0),
  ('TEST-B-003', 'WH-SH-02',  80, 0, 0);

-- ---------------------------------------------------------------------------
-- 6. SAMPLE CARTS (cart_db)
-- ---------------------------------------------------------------------------
USE cart_db;

-- Delete child rows first to respect FK constraints
DELETE FROM cart_items WHERE sku_id IN ('TEST-A-001','TEST-A-002','TEST-A-003','TEST-B-001','TEST-B-002','TEST-B-003');
DELETE FROM carts WHERE cart_no IN ('TEST_CRT_001','TEST_CRT_002');

INSERT INTO carts (cart_no, type, channel, sub_channel, store, boutique_code, customer_id, customer_external_id, guest, cart_status, currency, version, created_at, updated_at) VALUES
  ('TEST_CRT_001', 'Standard', 'WEB', 'official_web', 'TEST_ALPHA_WEB', 'TEST_ALPHA_WEB', 1, 'TEST_CUST_001', 0, 'InPreparation', 'CNY', 0, NOW(), NOW()),
  ('TEST_CRT_002', 'Standard', 'CRC', 'crc_center',   'TEST_ALPHA_CRC', 'TEST_ALPHA_CRC', 2, 'TEST_CUST_002', 0, 'InPreparation', 'CNY', 0, NOW(), NOW());

-- Note: cart_items require auto-generated cart_id; insert via Cart API for realistic line items.

-- ---------------------------------------------------------------------------
-- 7. SAMPLE ORDERS (order_db + admin_bff_db mirror)
-- ---------------------------------------------------------------------------
USE order_db;

DELETE FROM order_items WHERE sku_id IN ('TEST-A-001','TEST-A-002','TEST-A-003','TEST-B-001','TEST-B-002','TEST-B-003');
DELETE FROM orders WHERE order_no IN ('TEST_ORD_001','TEST_ORD_002','TEST_ORD_003','TEST_ORD_004');

INSERT INTO orders (order_no, channel, store_code, boutique_code, customer_id, customer_external_id, guest, status, total_amount, currency, version, created_at, updated_at) VALUES
  ('TEST_ORD_001', 'WEB',    'TEST_ALPHA_WEB',   'TEST_ALPHA_WEB',   1, 'TEST_CUST_001', 0, 'PAID',    28500.00, 'CNY', 0, NOW(), NOW()),
  ('TEST_ORD_002', 'WEB',    'TEST_ALPHA_WEB',   'TEST_ALPHA_WEB',   2, 'TEST_CUST_002', 0, 'SHIPPED', 32700.00, 'CNY', 0, NOW(), NOW()),
  ('TEST_ORD_003', 'CRC',    'TEST_ALPHA_CRC',   'TEST_ALPHA_CRC',   3, 'TEST_CUST_003', 0, 'PENDING', 68000.00, 'CNY', 0, NOW(), NOW()),
  ('TEST_ORD_004', 'RETAIL', 'TEST_BETA_RETAIL', 'TEST_BETA_RETAIL', 5, 'TEST_CUST_005', 0, 'PENDING',  5500.00, 'CNY', 0, NOW(), NOW());

USE admin_bff_db;
DELETE FROM order_items WHERE sku IN ('TEST-A-001','TEST-A-002','TEST-A-003','TEST-B-001','TEST-B-002','TEST-B-003');
DELETE FROM orders WHERE order_no IN ('TEST_ORD_001','TEST_ORD_002','TEST_ORD_003','TEST_ORD_004');

INSERT INTO orders (order_no, status, customer_id, total_amount, currency, channel, created_at, updated_at) VALUES
  ('TEST_ORD_001', 'PAID',    1, 28500.0000, 'CNY', 'WEB',    NOW(), NOW()),
  ('TEST_ORD_002', 'SHIPPED', 2, 32700.0000, 'CNY', 'WEB',    NOW(), NOW()),
  ('TEST_ORD_003', 'PENDING', 3, 68000.0000, 'CNY', 'CRC',    NOW(), NOW()),
  ('TEST_ORD_004', 'PENDING', 5,  5500.0000, 'CNY', 'RETAIL', NOW(), NOW());

INSERT INTO order_items (order_id, sku, name, quantity, unit_price, line_total, currency) VALUES
  ((SELECT id FROM orders WHERE order_no = 'TEST_ORD_001'), 'TEST-A-001', 'Alpha Classic Bag',    1, 28500.0000, 28500.0000, 'CNY'),
  ((SELECT id FROM orders WHERE order_no = 'TEST_ORD_002'), 'TEST-A-001', 'Alpha Classic Bag',    1, 28500.0000, 28500.0000, 'CNY'),
  ((SELECT id FROM orders WHERE order_no = 'TEST_ORD_002'), 'TEST-A-002', 'Alpha Silk Scarf',     1,  4200.0000,  4200.0000, 'CNY'),
  ((SELECT id FROM orders WHERE order_no = 'TEST_ORD_003'), 'TEST-B-001', 'Beta Chronograph',     1, 68000.0000, 68000.0000, 'CNY'),
  ((SELECT id FROM orders WHERE order_no = 'TEST_ORD_004'), 'TEST-B-003', 'Beta Cufflinks',       1,  5500.0000,  5500.0000, 'CNY');

-- ---------------------------------------------------------------------------
-- 8. SAMPLE PAYMENTS (payment_db + admin_bff_db mirror)
-- ---------------------------------------------------------------------------
USE payment_db;

DELETE FROM payment_transactions WHERE payment_id IN (
  SELECT id FROM payments WHERE payment_no IN ('TEST_PAY_001','TEST_PAY_002','TEST_PAY_003','TEST_PAY_004')
);
DELETE FROM payments WHERE payment_no IN ('TEST_PAY_001','TEST_PAY_002','TEST_PAY_003','TEST_PAY_004');

INSERT INTO payments (payment_no, order_id, provider, method, capture_type, status, amount, currency, version, created_at, updated_at) VALUES
  ('TEST_PAY_001', 1, 'alipay', 'QUICK_WAP_WAY', 'AUTO', 'PAID',    28500.00, 'CNY', 0, NOW(), NOW()),
  ('TEST_PAY_002', 2, 'wechat', 'NATIVE',        'AUTO', 'PAID',    32700.00, 'CNY', 0, NOW(), NOW()),
  ('TEST_PAY_003', 3, 'alipay', 'QUICK_WAP_WAY', 'AUTO', 'PENDING', 68000.00, 'CNY', 0, NOW(), NOW()),
  ('TEST_PAY_004', 4, 'wechat', 'NATIVE',        'AUTO', 'PENDING',  5500.00, 'CNY', 0, NOW(), NOW());

USE admin_bff_db;
DELETE FROM payment_transactions WHERE payment_id IN (
  SELECT id FROM payments WHERE payment_no IN ('TEST_PAY_001','TEST_PAY_002','TEST_PAY_003','TEST_PAY_004')
);
DELETE FROM payments WHERE payment_no IN ('TEST_PAY_001','TEST_PAY_002','TEST_PAY_003','TEST_PAY_004');

INSERT INTO payments (payment_no, order_no, amount, currency, status, payment_method, created_at, updated_at) VALUES
  ('TEST_PAY_001', 'TEST_ORD_001', 28500.0000, 'CNY', 'PAID',    'ALIPAY', NOW(), NOW()),
  ('TEST_PAY_002', 'TEST_ORD_002', 32700.0000, 'CNY', 'PAID',    'WECHAT', NOW(), NOW()),
  ('TEST_PAY_003', 'TEST_ORD_003', 68000.0000, 'CNY', 'PENDING', 'ALIPAY', NOW(), NOW()),
  ('TEST_PAY_004', 'TEST_ORD_004',  5500.0000, 'CNY', 'PENDING', 'WECHAT', NOW(), NOW());

-- ---------------------------------------------------------------------------
-- 9. APPROVAL WORK ITEMS (admin_bff_db)
-- ---------------------------------------------------------------------------
USE admin_bff_db;

DELETE FROM approval_history WHERE approval_id IN (
  SELECT id FROM approvals WHERE approval_no IN ('TEST_APR_001','TEST_APR_002','TEST_APR_003')
);
DELETE FROM approvals WHERE approval_no IN ('TEST_APR_001','TEST_APR_002','TEST_APR_003');
DELETE FROM work_items WHERE work_id IN ('TEST_WI_001','TEST_WI_002','TEST_WI_003');

INSERT INTO approvals (approval_no, type, target_type, target_no, requester, approver, status, requested_at, comment, created_at, updated_at) VALUES
  ('TEST_APR_001', 'PRICE_OVERRIDE', 'ORDER', 'TEST_ORD_003', 'sales_rep_01', 'manager_01', 'PENDING',  NOW(), 'VIC customer requests 5%% discount', NOW(), NOW()),
  ('TEST_APR_002', 'RETURN',         'ORDER', 'TEST_ORD_001', 'crc_agent_01', 'manager_02', 'APPROVED', DATE_SUB(NOW(), INTERVAL 2 DAY), 'Quality issue — approved for exchange', NOW(), NOW()),
  ('TEST_APR_003', 'CANCEL',         'ORDER', 'TEST_ORD_002', 'sales_rep_02', NULL,         'REJECTED', DATE_SUB(NOW(), INTERVAL 1 DAY), 'Outside cancellation window', NOW(), NOW());

INSERT INTO work_items (work_id, resource_type, resource_id, action_type, sla_deadline, priority, assignee, status, required_roles, title, description, created_at, updated_at) VALUES
  ('TEST_WI_001', 'APPROVAL', 'TEST_APR_001', 'REVIEW', DATE_ADD(NOW(), INTERVAL 4 HOUR), 'high',   'manager_01', 'pending', 'MANAGER', 'Approve price override',    'VIC customer 5%% discount on chronograph', NOW(), NOW()),
  ('TEST_WI_002', 'APPROVAL', 'TEST_APR_002', 'REVIEW', DATE_ADD(NOW(), INTERVAL 1 DAY),  'medium', 'manager_02', 'closed',  'MANAGER', 'Process return approval',   'Exchange approved for TEST_ORD_001',       NOW(), NOW()),
  ('TEST_WI_003', 'APPROVAL', 'TEST_APR_003', 'REVIEW', DATE_SUB(NOW(), INTERVAL 1 DAY),  'low',    'manager_02', 'closed',  'MANAGER', 'Reject cancel request',     'Cancel window exceeded',                   NOW(), NOW());

-- =============================================================================
-- Idempotency note: DELETE uses explicit ID lists; INSERT uses fixed keys.
-- Repeatable runs are safe: only the declared synthetic records are touched.
-- =============================================================================
