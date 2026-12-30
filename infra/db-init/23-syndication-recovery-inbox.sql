CREATE TABLE IF NOT EXISTS syndication.recovery_cursor (
    family_id UUID PRIMARY KEY,
    last_sequence BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS syndication.recovery_inbox (
    event_id UUID PRIMARY KEY,
    family_id UUID NOT NULL,
    sequence BIGINT NOT NULL,
    envelope JSONB NOT NULL,
    UNIQUE (family_id, sequence)
);
CREATE TABLE IF NOT EXISTS syndication.recovery_effect (
    family_id UUID NOT NULL,
    effect_key TEXT NOT NULL,
    envelope JSONB NOT NULL,
    PRIMARY KEY (family_id, effect_key)
);
CREATE TABLE IF NOT EXISTS syndication.recovery_quarantine (
    partition_id INTEGER NOT NULL,
    broker_offset BIGINT NOT NULL,
    family_id UUID,
    reason TEXT NOT NULL CHECK (reason IN ('INVALID', 'GAP', 'CONFLICT')),
    record_key BYTEA,
    envelope BYTEA,
    resolved_at TIMESTAMPTZ,
    PRIMARY KEY (partition_id, broker_offset)
);
