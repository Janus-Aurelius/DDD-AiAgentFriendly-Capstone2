CREATE TABLE IF NOT EXISTS syndication.publication_destination (
    code TEXT PRIMARY KEY,
    mapping_version TEXT NOT NULL,
    listing_locale TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS syndication.publication_attempt (
    ordinal BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    destination TEXT NOT NULL REFERENCES syndication.publication_destination(code),
    request_id UUID NOT NULL,
    family_id UUID NOT NULL,
    sku_id UUID NOT NULL,
    release_id UUID NOT NULL,
    release_version BIGINT NOT NULL CHECK (release_version > 0),
    release_event_id UUID NOT NULL,
    market TEXT NOT NULL,
    channel TEXT NOT NULL,
    mapping_version TEXT NOT NULL,
    listing_locale TEXT NOT NULL,
    submitter_issuer TEXT NOT NULL,
    submitter_subject TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (destination, request_id)
);
CREATE INDEX IF NOT EXISTS publication_attempt_latest
    ON syndication.publication_attempt (destination, sku_id, ordinal DESC);

CREATE TABLE IF NOT EXISTS syndication.publication_feedback (
    destination TEXT NOT NULL,
    message_id UUID NOT NULL,
    request_id UUID NOT NULL,
    outcome TEXT NOT NULL CHECK (outcome IN ('ACCEPTED', 'REJECTED')),
    reason_code TEXT NOT NULL,
    evidence_id UUID NOT NULL,
    source_occurred_at TIMESTAMPTZ NOT NULL,
    source_issuer TEXT NOT NULL,
    source_subject TEXT NOT NULL,
    matched_on_receipt BOOLEAN NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (destination, message_id, request_id, outcome, reason_code, evidence_id,
                 source_occurred_at, source_issuer, source_subject)
);
CREATE INDEX IF NOT EXISTS publication_feedback_attempt
    ON syndication.publication_feedback (destination, request_id);
