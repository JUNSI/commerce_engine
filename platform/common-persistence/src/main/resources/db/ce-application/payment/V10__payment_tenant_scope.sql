-- Tenant ownership on payment/refund rows (idempotent column addition via Flyway single run).
ALTER TABLE payments ADD COLUMN tenant_id VARCHAR(64);
ALTER TABLE refunds ADD COLUMN tenant_id VARCHAR(64);

UPDATE payments SET tenant_id = (
    SELECT MIN(pi.tenant_id) FROM payment_intents pi WHERE pi.payment_no = payments.payment_no
) WHERE tenant_id IS NULL AND EXISTS (
    SELECT 1 FROM payment_intents pi WHERE pi.payment_no = payments.payment_no
);
UPDATE payments SET tenant_id = 'default' WHERE tenant_id IS NULL;

UPDATE refunds SET tenant_id = (
    SELECT MIN(p.tenant_id) FROM payments p WHERE p.id = refunds.payment_id
) WHERE tenant_id IS NULL AND EXISTS (
    SELECT 1 FROM payments p WHERE p.id = refunds.payment_id
);
UPDATE refunds SET tenant_id = 'default' WHERE tenant_id IS NULL;

CREATE INDEX idx_payments_tenant_created ON payments (tenant_id, created_at);
CREATE INDEX idx_refunds_tenant ON refunds (tenant_id);
