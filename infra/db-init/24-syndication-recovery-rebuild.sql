CREATE TABLE IF NOT EXISTS syndication.recovery_rebuild (
    id UUID PRIMARY KEY,
    family_id UUID NOT NULL,
    checkpoint_sequence BIGINT NOT NULL CHECK (checkpoint_sequence >= 0),
    rebuilt_through BIGINT NOT NULL CHECK (rebuilt_through >= checkpoint_sequence),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
