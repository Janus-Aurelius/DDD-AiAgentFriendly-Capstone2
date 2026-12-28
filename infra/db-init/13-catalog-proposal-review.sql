CREATE TABLE IF NOT EXISTS catalog.proposal_review (
    id UUID PRIMARY KEY,
    proposal_id UUID NOT NULL UNIQUE REFERENCES catalog.proposal_submission(id),
    reviewer_issuer TEXT NOT NULL,
    reviewer_subject TEXT NOT NULL,
    outcome TEXT NOT NULL CHECK (outcome IN ('APPROVED', 'REJECTED')),
    grant_policy_version TEXT NOT NULL CHECK (btrim(grant_policy_version) <> ''),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
