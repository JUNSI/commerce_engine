-- R1-401/402: Saga step executor enhancements
-- DO NOT REWRITE: Use expand-contract for future changes.

ALTER TABLE saga_steps
    ADD COLUMN IF NOT EXISTS step_timeout VARCHAR(16),
    ADD COLUMN IF NOT EXISTS max_retry INT DEFAULT 0,
    ADD COLUMN IF NOT EXISTS wait_condition VARCHAR(64),
    ADD COLUMN IF NOT EXISTS on_result_mapping VARCHAR(512),
    ADD COLUMN IF NOT EXISTS timeout_action VARCHAR(32),
    ADD COLUMN IF NOT EXISTS input_schema VARCHAR(256),
    ADD COLUMN IF NOT EXISTS output_schema VARCHAR(256);
