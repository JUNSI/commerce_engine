-- R2-1126 Compliance gate minimum set enhancement
-- Add rule_id/rule_version for audit trail and gRPC response

ALTER TABLE compliance_checks
    ADD COLUMN rule_id VARCHAR(64) NULL AFTER channel,
    ADD COLUMN rule_version VARCHAR(16) NULL AFTER rule_id;
