CREATE TABLE IF NOT EXISTS taxonomy.schema_publish_audit (
    decision_id UUID PRIMARY KEY,
    category_id UUID NOT NULL,
    actor_issuer TEXT NOT NULL,
    actor_subject TEXT NOT NULL,
    grant_policy_version TEXT NOT NULL CHECK (btrim(grant_policy_version) <> ''),
    expected_version BIGINT NOT NULL CHECK (expected_version >= 0),
    result_version BIGINT NOT NULL CHECK (result_version = expected_version + 1),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
