-- Add sync_state and sync_diffs for care ticket sync visibility
ALTER TABLE care_tickets
  ADD COLUMN sync_state VARCHAR(24) NULL DEFAULT 'SYNCED' COMMENT 'SYNCED|PENDING|DIFF|FAILED',
  ADD COLUMN sync_diffs JSON NULL COMMENT 'Array of field-level sync diffs';
