CREATE TABLE IF NOT EXISTS catalog.recovery_fact_counter (
    family_id UUID PRIMARY KEY,
    last_sequence BIGINT NOT NULL CHECK (last_sequence > 0)
);

CREATE TABLE IF NOT EXISTS catalog.recovery_fact_outbox (
    event_id UUID PRIMARY KEY,
    family_id UUID NOT NULL,
    sequence BIGINT NOT NULL CHECK (sequence > 0),
    topic TEXT NOT NULL CHECK (topic = 'catalog.recovery.facts.v1'),
    envelope JSONB NOT NULL CHECK (jsonb_typeof(envelope) = 'object'),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (family_id, sequence)
);
