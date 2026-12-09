-- Completed order commands keep their original acceptance result after the order or Outbox advances.
ALTER TABLE scoped_command_receipt
    ADD COLUMN order_version BIGINT NULL,
    ADD COLUMN projection_event_id VARCHAR(64) COLLATE utf8mb4_0900_bin NULL,
    ADD CONSTRAINT ck_scoped_receipt_order_result CHECK (
        (order_version IS NULL AND projection_event_id IS NULL
            AND (command_name <> 'ORDER_ACCEPT' OR result_id IS NULL))
        OR (command_name = 'ORDER_ACCEPT' AND result_id IS NOT NULL
            AND order_version IS NOT NULL AND order_version >= 0
            AND projection_event_id IS NOT NULL AND CHAR_LENGTH(projection_event_id) > 0)
    );
