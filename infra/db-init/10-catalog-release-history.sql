CREATE TABLE IF NOT EXISTS catalog.family_release (
    release_id UUID PRIMARY KEY,
    family_id UUID NOT NULL,
    release_version BIGINT NOT NULL CHECK (release_version > 0),
    category_id UUID NOT NULL,
    schema_version BIGINT NOT NULL CHECK (schema_version > 0),
    market TEXT NOT NULL,
    channel TEXT NOT NULL,
    publisher_issuer TEXT NOT NULL,
    publisher_subject TEXT NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (family_id, release_version)
);

CREATE INDEX IF NOT EXISTS family_release_scope_current_idx
    ON catalog.family_release (family_id, market, channel, release_version DESC);
