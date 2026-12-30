-- Metadata-only DAM identity. Binary locations and renditions belong to a later increment.
CREATE TABLE IF NOT EXISTS dam.reviewed_asset (
    id UUID PRIMARY KEY,
    licence_id UUID NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE IF NOT EXISTS dam.reviewed_asset_revision (
    asset_id UUID NOT NULL REFERENCES dam.reviewed_asset(id),
    version BIGINT NOT NULL CHECK (version > 0),
    title TEXT NOT NULL,
    provenance TEXT NOT NULL,
    holder_id UUID NOT NULL,
    holder_name TEXT NOT NULL,
    rights_state TEXT NOT NULL CHECK (rights_state IN ('VERIFIED','UNVERIFIED','WITHDRAWN')),
    purpose TEXT NOT NULL,
    market TEXT NOT NULL,
    channel TEXT NOT NULL,
    destination TEXT NOT NULL,
    valid_from TIMESTAMPTZ NOT NULL,
    valid_until TIMESTAMPTZ NOT NULL CHECK (valid_until > valid_from),
    evidence_id UUID,
    reviewer_issuer TEXT NOT NULL,
    reviewer_subject TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CHECK (rights_state = 'UNVERIFIED' OR evidence_id IS NOT NULL),
    PRIMARY KEY (asset_id, version)
);

-- Idempotent notice staging, independent of the rights decision and the legacy relay.
CREATE TABLE IF NOT EXISTS dam.reviewed_licence_notice (
    id UUID PRIMARY KEY,
    asset_id UUID NOT NULL,
    version BIGINT NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('EXPIRING','EXPIRED')),
    effective_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (asset_id, version, kind),
    FOREIGN KEY (asset_id, version) REFERENCES dam.reviewed_asset_revision(asset_id, version)
);
