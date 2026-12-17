-- Never infer a release or a trace for orders predating the trusted admission boundary.
ALTER TABLE order_ownership
    ADD COLUMN creation_release_id VARCHAR(128),
    ADD COLUMN creation_trace_id VARCHAR(64);
