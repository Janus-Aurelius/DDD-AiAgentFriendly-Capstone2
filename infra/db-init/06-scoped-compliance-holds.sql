CREATE TABLE IF NOT EXISTS compliance.scoped_hold (
    hold_id UUID PRIMARY KEY,
    family_id UUID NOT NULL,
    sku_id UUID,
    lot TEXT,
    market TEXT,
    channel TEXT,
    reason TEXT NOT NULL,
    placement_evidence UUID NOT NULL,
    placed_issuer TEXT NOT NULL,
    placed_subject TEXT NOT NULL,
    placed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    version BIGINT NOT NULL DEFAULT 1,
    clearance_evidence UUID,
    cleared_issuer TEXT,
    cleared_subject TEXT,
    cleared_at TIMESTAMPTZ,
    CHECK (lot IS NULL OR sku_id IS NOT NULL),
    CHECK ((version = 1 AND clearance_evidence IS NULL AND cleared_issuer IS NULL
                       AND cleared_subject IS NULL AND cleared_at IS NULL)
        OR (version = 2 AND clearance_evidence IS NOT NULL AND cleared_issuer IS NOT NULL
                       AND cleared_subject IS NOT NULL AND cleared_at IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS idx_scoped_hold_active_family
    ON compliance.scoped_hold (family_id) WHERE cleared_at IS NULL;
