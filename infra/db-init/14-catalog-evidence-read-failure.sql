CREATE TABLE IF NOT EXISTS catalog.evidence_read_failure (
    id UUID PRIMARY KEY,
    actor_issuer TEXT,
    actor_subject TEXT,
    actor_type TEXT CHECK (actor_type IN ('HUMAN', 'MACHINE')),
    reason TEXT NOT NULL CHECK (reason IN ('DENIED', 'UNAVAILABLE')),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CHECK ((actor_issuer IS NULL AND actor_subject IS NULL AND actor_type IS NULL)
        OR (actor_issuer IS NOT NULL AND actor_subject IS NOT NULL AND actor_type IS NOT NULL))
);
