CREATE SCHEMA IF NOT EXISTS pim_security;

CREATE TABLE IF NOT EXISTS pim_security.command_failure (
    id UUID PRIMARY KEY,
    operation TEXT NOT NULL CHECK (operation IN
        ('DRAFT_CREATE', 'DRAFT_EDIT', 'PROPOSAL_SUBMIT', 'PROPOSAL_REVIEW',
         'RELEASE_PUBLISH', 'HOLD_PLACE', 'HOLD_CLEAR', 'SCHEMA_PUBLISH')),
    actor_issuer TEXT,
    actor_subject TEXT,
    actor_type TEXT CHECK (actor_type IN ('HUMAN', 'MACHINE')),
    reason TEXT NOT NULL CHECK (reason IN ('DENIED', 'REJECTED', 'UNAVAILABLE')),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CHECK ((actor_issuer IS NULL AND actor_subject IS NULL AND actor_type IS NULL)
        OR (actor_issuer IS NOT NULL AND actor_subject IS NOT NULL AND actor_type IS NOT NULL))
);
