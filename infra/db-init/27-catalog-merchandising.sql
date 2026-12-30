-- Logical SKU references preserve history without preventing existing Catalog deletion or retirement.
CREATE TABLE IF NOT EXISTS catalog.merchandising_relation (
    id UUID PRIMARY KEY,
    source_sku UUID NOT NULL,
    target_sku UUID NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('ACCESSORY', 'ALTERNATIVE')),
    CHECK (source_sku <> target_sku),
    UNIQUE (source_sku, target_sku, kind)
);

CREATE TABLE IF NOT EXISTS catalog.merchandising_revision (
    relation_id UUID NOT NULL REFERENCES catalog.merchandising_relation(id),
    version BIGINT NOT NULL CHECK (version > 0),
    state TEXT NOT NULL CHECK (state IN ('DRAFT', 'APPROVED', 'WITHDRAWN')),
    evidence_id UUID NOT NULL,
    rationale TEXT NOT NULL CHECK (char_length(btrim(rationale)) BETWEEN 1 AND 500),
    actor_issuer TEXT NOT NULL,
    actor_subject TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (relation_id, version)
);
