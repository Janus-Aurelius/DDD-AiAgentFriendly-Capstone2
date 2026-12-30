CREATE TABLE IF NOT EXISTS syndication.publication_schedule (
    request_id UUID PRIMARY KEY,
    source_id TEXT NOT NULL,
    destination TEXT NOT NULL,
    external_item TEXT NOT NULL,
    family_id UUID NOT NULL,
    sku_id UUID NOT NULL,
    release_id UUID NOT NULL,
    release_version BIGINT NOT NULL CHECK (release_version > 0),
    embargo_at TIMESTAMPTZ NOT NULL,
    intention TEXT NOT NULL CHECK (intention = 'PUBLISH'),
    state TEXT NOT NULL CHECK (state IN ('SCHEDULED','WITHHELD','DISPATCHING','RETRYING',
        'ACKNOWLEDGED','FAILED','SUPERSEDED','UNCERTAIN')),
    due_at TIMESTAMPTZ NOT NULL,
    lease_until TIMESTAMPTZ,
    generation BIGINT NOT NULL DEFAULT 0,
    send_started BOOLEAN NOT NULL DEFAULT FALSE,
    sends INTEGER NOT NULL DEFAULT 0 CHECK (sends BETWEEN 0 AND 3),
    checks INTEGER NOT NULL DEFAULT 0 CHECK (checks BETWEEN 0 AND 3),
    reason TEXT
);
CREATE INDEX IF NOT EXISTS publication_schedule_due ON syndication.publication_schedule (due_at, request_id);

CREATE TABLE IF NOT EXISTS syndication.publication_schedule_transition (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES syndication.publication_schedule(request_id),
    generation BIGINT NOT NULL,
    state TEXT NOT NULL,
    reason TEXT,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
