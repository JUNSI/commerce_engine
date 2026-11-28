-- Saga Orchestrator Schema Enhancement (P0-2)
-- Adds fields for: total_steps, completed_at, dry_run, service_name, action_type, compensate_action, compensated

ALTER TABLE saga_instances
    ADD COLUMN total_steps INT DEFAULT 0 AFTER current_step,
    ADD COLUMN completed_at DATETIME(3) AFTER locked_at,
    ADD COLUMN dry_run BOOLEAN DEFAULT FALSE AFTER completed_at;

ALTER TABLE saga_steps
    ADD COLUMN service_name VARCHAR(64) AFTER step_index,
    ADD COLUMN action_type VARCHAR(64) AFTER service_name,
    ADD COLUMN compensate_action VARCHAR(64) AFTER action_type,
    ADD COLUMN compensated BOOLEAN DEFAULT FALSE AFTER status;
