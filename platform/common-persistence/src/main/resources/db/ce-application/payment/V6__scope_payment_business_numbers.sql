-- Retain the original business-number comparison. Scope only existing ownership rows.
ALTER TABLE payments
    MODIFY payment_no VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    ADD UNIQUE KEY uk_payment_id_number (id, payment_no);

ALTER TABLE payment_ownership
    ADD COLUMN payment_no VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL,
    ADD UNIQUE KEY uk_payment_owner_id_tenant (payment_id, tenant_id);

UPDATE payment_ownership AS ownership
JOIN payments AS transaction_record ON transaction_record.id = ownership.payment_id
SET ownership.payment_no = transaction_record.payment_no;

ALTER TABLE payment_ownership
    MODIFY payment_no VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    ADD UNIQUE KEY uk_payment_tenant_number (tenant_id, payment_no),
    ADD CONSTRAINT fk_payment_ownership_payment_number FOREIGN KEY (payment_id, payment_no)
        REFERENCES payments(id, payment_no);

ALTER TABLE payments DROP INDEX uk_payment_no;

ALTER TABLE refunds
    MODIFY refund_no VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    ADD UNIQUE KEY uk_refund_id_number (id, refund_no);

ALTER TABLE refund_ownership
    ADD COLUMN refund_no VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL,
    ADD COLUMN tenant_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL;

UPDATE refund_ownership AS ownership
JOIN refunds AS transaction_record ON transaction_record.id = ownership.refund_id
JOIN payment_ownership AS original ON original.payment_id = ownership.original_payment_id
SET ownership.refund_no = transaction_record.refund_no, ownership.tenant_id = original.tenant_id;

ALTER TABLE refund_ownership
    MODIFY refund_no VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY tenant_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    ADD UNIQUE KEY uk_refund_tenant_number (tenant_id, refund_no),
    ADD CONSTRAINT fk_refund_ownership_refund_number FOREIGN KEY (refund_id, refund_no)
        REFERENCES refunds(id, refund_no),
    ADD CONSTRAINT fk_refund_ownership_original_payment_tenant FOREIGN KEY (original_payment_id, tenant_id)
        REFERENCES payment_ownership(payment_id, tenant_id);

ALTER TABLE refunds DROP INDEX uk_refund_no;
