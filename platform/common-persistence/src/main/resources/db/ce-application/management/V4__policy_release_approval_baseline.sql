-- P0-15/17: approval baseline, validated facts, readiness and optimistic/pessimistic release concurrency.
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS baseline_release_no VARCHAR(64);
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS baseline_content_hash VARCHAR(64);
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS validated_by VARCHAR(128);
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS validated_at DATETIME(3);
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS readiness_json TEXT;
