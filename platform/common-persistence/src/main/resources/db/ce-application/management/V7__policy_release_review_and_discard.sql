-- Policy review rejection and draft discard governance fields.
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS rejected_by VARCHAR(128);
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS rejected_at DATETIME(3);
ALTER TABLE policy_releases ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(1024);
