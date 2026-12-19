ALTER TABLE stores ADD COLUMN opening_hours TEXT;
ALTER TABLE stores ADD COLUMN status VARCHAR(16);
UPDATE stores SET status = 'ACTIVE' WHERE status IS NULL;
