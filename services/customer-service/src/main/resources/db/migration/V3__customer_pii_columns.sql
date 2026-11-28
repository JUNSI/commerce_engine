-- R1-208: Customer domain V3 — PII dual-write expansion
-- DO NOT REWRITE: Use expand-contract for future changes.
-- Plaintext columns remain for read-back compatibility during dual-write phase.

ALTER TABLE customers
    ADD COLUMN IF NOT EXISTS name_enc VARCHAR(512),
    ADD COLUMN IF NOT EXISTS phone_enc VARCHAR(512),
    ADD COLUMN IF NOT EXISTS phone_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS email_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS name_pinyin VARCHAR(256);

-- hash columns for exact lookup
ALTER TABLE customers
    ADD UNIQUE KEY IF NOT EXISTS uk_phone_hash (phone_hash),
    ADD KEY IF NOT EXISTS idx_email_hash (email_hash);

-- FULLTEXT index for pinyin fuzzy search
ALTER TABLE customers
    ADD FULLTEXT INDEX IF NOT EXISTS idx_name_pinyin (name_pinyin);
