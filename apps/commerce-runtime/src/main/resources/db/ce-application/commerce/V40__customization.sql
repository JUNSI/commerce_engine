-- R2.6 Product customization: optional string key/value attributes on quotes and quote lines.
-- Gated by ce.customization.enabled (default false); requests carrying customization while
-- disabled are rejected with INVALID_REQUEST "customization module disabled".

ALTER TABLE quotes ADD COLUMN IF NOT EXISTS customization_json LONGTEXT;
ALTER TABLE quote_lines ADD COLUMN IF NOT EXISTS customization_json TEXT;
