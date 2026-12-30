ALTER TABLE compliance.scoped_policy_assessment
    ADD COLUMN IF NOT EXISTS schema_version BIGINT,
    ADD COLUMN IF NOT EXISTS release_policy JSONB,
    ADD COLUMN IF NOT EXISTS hold_versions JSONB;
