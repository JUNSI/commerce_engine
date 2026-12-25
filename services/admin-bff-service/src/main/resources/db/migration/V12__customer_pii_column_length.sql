-- C-06: expand customer PII columns for AES-GCM ciphertext storage (idempotent best-effort).
ALTER TABLE customers MODIFY COLUMN phone VARCHAR(512);
ALTER TABLE customers MODIFY COLUMN email VARCHAR(512);
