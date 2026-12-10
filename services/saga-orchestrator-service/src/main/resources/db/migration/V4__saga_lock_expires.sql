-- B1-E Saga DB optimistic locking: lock expiry (R1-403)
ALTER TABLE saga_instances
    ADD COLUMN lock_expires_at DATETIME(3);
