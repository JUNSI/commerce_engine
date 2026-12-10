-- Phase 3: Saga fallback context storage
ALTER TABLE saga_instances
    ADD COLUMN context JSON;
