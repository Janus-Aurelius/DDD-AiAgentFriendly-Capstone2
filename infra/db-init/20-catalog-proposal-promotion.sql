CREATE TABLE IF NOT EXISTS catalog.proposal_promotion (
    proposal_id UUID PRIMARY KEY REFERENCES catalog.proposal_submission(id),
    review_id UUID NOT NULL REFERENCES catalog.proposal_review(id),
    actor_issuer TEXT NOT NULL,
    actor_subject TEXT NOT NULL,
    operation_key UUID NOT NULL,
    request JSONB NOT NULL,
    grant_policy_version TEXT NOT NULL,
    assessment_id UUID NOT NULL,
    result_family_version BIGINT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (actor_issuer, actor_subject, operation_key)
);

ALTER TABLE pim_security.command_failure DROP CONSTRAINT IF EXISTS command_failure_operation_check;
ALTER TABLE pim_security.command_failure ADD CONSTRAINT command_failure_operation_check CHECK (operation IN
    ('DRAFT_CREATE', 'DRAFT_EDIT', 'PROPOSAL_SUBMIT', 'PROPOSAL_REVIEW', 'RELEASE_PUBLISH',
     'HOLD_PLACE', 'HOLD_CLEAR', 'SCHEMA_PUBLISH', 'SUPPLIER_STAGE', 'PROPOSAL_PROMOTE'));
