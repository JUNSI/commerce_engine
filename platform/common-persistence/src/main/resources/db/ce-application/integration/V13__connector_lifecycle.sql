-- Connector lifecycle governance: separate enable/disable (per instance) and retire (per connector)
-- from health status. Additive + idempotent so rollback never breaks existing data.

ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS lifecycle_changed_at DATETIME(3) NULL;
ALTER TABLE connector_instances ADD COLUMN IF NOT EXISTS lifecycle_changed_by VARCHAR(128) NULL;

ALTER TABLE connectors ADD COLUMN IF NOT EXISTS retired BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE connectors ADD COLUMN IF NOT EXISTS retired_at DATETIME(3) NULL;
ALTER TABLE connectors ADD COLUMN IF NOT EXISTS retired_by VARCHAR(128) NULL;
