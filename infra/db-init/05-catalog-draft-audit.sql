CREATE TABLE IF NOT EXISTS catalog.draft_creation_audit (
    decision_id UUID PRIMARY KEY,
    actor_issuer TEXT NOT NULL,
    actor_subject TEXT NOT NULL,
    actor_type TEXT NOT NULL CHECK (actor_type = 'HUMAN'),
    family_id UUID NOT NULL,
    category_id UUID NOT NULL,
    policy_version TEXT NOT NULL,
    result_version BIGINT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
