ALTER TABLE stores ADD COLUMN channels VARCHAR(128);
ALTER TABLE stores ADD COLUMN edd_type VARCHAR(32);
ALTER TABLE stores ADD COLUMN edd_lead_time_hours INT;
ALTER TABLE stores ADD COLUMN edd_cutoff_time VARCHAR(8);
