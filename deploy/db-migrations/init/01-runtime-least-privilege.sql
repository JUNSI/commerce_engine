-- P0-13/P0-31 least-privilege runtime database users.
-- Local/bootstrap placeholder passwords MUST be replaced by Vault/secret injection in real deployments.
-- Each runtime owns exactly one schema and has no DML/DDL privileges on other applications' schemas.
CREATE USER IF NOT EXISTS 'commerce_api'@'%' IDENTIFIED BY 'commerce_pass';
CREATE USER IF NOT EXISTS 'payment_api'@'%' IDENTIFIED BY 'commerce_pass';
CREATE USER IF NOT EXISTS 'integration_api'@'%' IDENTIFIED BY 'commerce_pass';
CREATE USER IF NOT EXISTS 'management_api'@'%' IDENTIFIED BY 'commerce_pass';
CREATE USER IF NOT EXISTS 'admin_bff_api'@'%' IDENTIFIED BY 'commerce_pass';

GRANT ALL PRIVILEGES ON commerce_runtime.* TO 'commerce_api'@'%';
GRANT ALL PRIVILEGES ON payment_runtime.* TO 'payment_api'@'%';
GRANT ALL PRIVILEGES ON integration_runtime.* TO 'integration_api'@'%';
GRANT ALL PRIVILEGES ON management_runtime.* TO 'management_api'@'%';
GRANT ALL PRIVILEGES ON admin_bff_db.* TO 'admin_bff_api'@'%';

-- Explicit denials: Admin BFF and Management must not mutate Commerce/Payment owned transaction tables.
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'admin_bff_api'@'%';
GRANT ALL PRIVILEGES ON admin_bff_db.* TO 'admin_bff_api'@'%';
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'management_api'@'%';
GRANT ALL PRIVILEGES ON management_runtime.* TO 'management_api'@'%';
FLUSH PRIVILEGES;
