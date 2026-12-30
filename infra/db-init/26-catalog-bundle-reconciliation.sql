-- Internal lab projection. The committed Catalog fact journal is the source of truth.
CREATE TABLE IF NOT EXISTS catalog.bundle_reconciliation_progress (
    component_family_id UUID PRIMARY KEY,
    completed_sequence BIGINT NOT NULL DEFAULT 0 CHECK (completed_sequence >= 0),
    last_bundle_id UUID
);

CREATE TABLE IF NOT EXISTS catalog.bundle_dependency_blocker (
    bundle_variant_id UUID NOT NULL REFERENCES catalog.product_variant(id) ON DELETE CASCADE,
    component_family_id UUID NOT NULL,
    origin_kind TEXT NOT NULL CHECK (origin_kind IN ('hold', 'retirement')),
    origin_id UUID NOT NULL,
    fact_sequence BIGINT NOT NULL CHECK (fact_sequence > 0),
    PRIMARY KEY (bundle_variant_id, component_family_id, origin_kind, origin_id)
);
