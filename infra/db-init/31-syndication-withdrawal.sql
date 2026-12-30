CREATE TABLE IF NOT EXISTS syndication.publication_withdrawal (
    id UUID PRIMARY KEY,
    destination TEXT NOT NULL,
    publication_request UUID NOT NULL,
    hold_id UUID NOT NULL,
    hold_version BIGINT NOT NULL CHECK (hold_version > 0),
    external_listing UUID,
    state TEXT NOT NULL CHECK (state IN ('REQUESTED','PENDING','CONFIRMED','REJECTED','RETRYING','UNKNOWN','SUPERSEDED')),
    generation BIGINT NOT NULL DEFAULT 0,
    polls INTEGER NOT NULL DEFAULT 0,
    due_at TIMESTAMPTZ NOT NULL,
    lease_until TIMESTAMPTZ,
    UNIQUE (destination, publication_request, hold_id, hold_version),
    FOREIGN KEY (destination, publication_request) REFERENCES syndication.publication_attempt(destination, request_id)
);

CREATE TABLE IF NOT EXISTS syndication.publication_withdrawal_event (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    withdrawal_id UUID NOT NULL REFERENCES syndication.publication_withdrawal(id),
    generation BIGINT NOT NULL,
    state TEXT NOT NULL,
    evidence_id UUID,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (withdrawal_id, state, evidence_id)
);
