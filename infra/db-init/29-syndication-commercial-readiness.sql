CREATE TABLE IF NOT EXISTS syndication.commercial_observation (
    source_id TEXT NOT NULL,
    destination TEXT NOT NULL,
    external_item TEXT NOT NULL,
    source_version BIGINT NOT NULL CHECK (source_version > 0),
    source_at TIMESTAMPTZ NOT NULL,
    price NUMERIC,
    currency TEXT,
    ats INTEGER,
    issuer TEXT NOT NULL,
    subject TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    conflicting BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (source_id, destination, external_item, source_version)
);

CREATE TABLE IF NOT EXISTS syndication.commercial_readiness_evaluation (
    id UUID PRIMARY KEY,
    source_id TEXT NOT NULL,
    destination TEXT NOT NULL,
    external_item TEXT NOT NULL,
    sku_id UUID NOT NULL,
    source_version BIGINT,
    release_id UUID,
    listing_request_id UUID,
    listing_outcome TEXT,
    reason TEXT NOT NULL,
    purchase_candidate BOOLEAN NOT NULL,
    evaluated_at TIMESTAMPTZ NOT NULL
);
