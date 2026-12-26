-- D-06: policy release channel/store granular scope (idempotent additive columns).
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS channel VARCHAR(64);
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS store_code VARCHAR(64);
