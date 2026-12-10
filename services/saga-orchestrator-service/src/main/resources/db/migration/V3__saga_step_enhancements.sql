-- R1-401/402: Saga step executor enhancements
-- DO NOT REWRITE: Use expand-contract for future changes.

ALTER TABLE saga_steps
    ADD COLUMN step_timeout VARCHAR(16),
    ADD COLUMN max_retry INT DEFAULT 0,
    ADD COLUMN wait_condition VARCHAR(64),
    ADD COLUMN on_result_mapping VARCHAR(512),
    ADD COLUMN timeout_action VARCHAR(32),
    ADD COLUMN input_schema VARCHAR(256),
    ADD COLUMN output_schema VARCHAR(256);
