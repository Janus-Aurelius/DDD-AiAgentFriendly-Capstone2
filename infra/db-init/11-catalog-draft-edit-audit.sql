CREATE TABLE IF NOT EXISTS catalog.draft_edit_audit (
    decision_id UUID PRIMARY KEY,
    actor_issuer TEXT NOT NULL,
    actor_subject TEXT NOT NULL,
    actor_type TEXT NOT NULL CHECK (actor_type = 'HUMAN'),
    family_id UUID NOT NULL,
    category_id UUID NOT NULL,
    policy_version TEXT NOT NULL,
    expected_version BIGINT NOT NULL,
    result_version BIGINT NOT NULL CHECK (result_version > expected_version),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
