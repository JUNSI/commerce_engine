-- Add missing trace_id column to outbox_events (platform OutboxEvent entity requires it)
ALTER TABLE outbox_events
    ADD COLUMN trace_id VARCHAR(64);
