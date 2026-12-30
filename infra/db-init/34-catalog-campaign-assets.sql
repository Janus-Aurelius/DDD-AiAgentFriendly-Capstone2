-- Catalog-owned composition for the selected synthetic campaign. Pins are logical cross-context references.
CREATE TABLE IF NOT EXISTS catalog.campaign_asset_set (
    id UUID PRIMARY KEY,
    family_id UUID NOT NULL,
    sku_id UUID NOT NULL,
    release_id UUID NOT NULL REFERENCES catalog.family_release(release_id),
    release_version BIGINT NOT NULL CHECK (release_version > 0),
    regional_item_id UUID NOT NULL,
    regional_version BIGINT NOT NULL CHECK (regional_version > 0),
    locale TEXT NOT NULL,
    market TEXT NOT NULL,
    channel TEXT NOT NULL,
    destination TEXT NOT NULL,
    purpose TEXT NOT NULL,
    campaign_start TIMESTAMPTZ NOT NULL,
    campaign_end TIMESTAMPTZ NOT NULL CHECK (campaign_end > campaign_start),
    UNIQUE (sku_id, release_id, destination, purpose, campaign_start, campaign_end)
);

CREATE TABLE IF NOT EXISTS catalog.campaign_asset_revision (
    set_id UUID NOT NULL REFERENCES catalog.campaign_asset_set(id),
    version BIGINT NOT NULL CHECK (version > 0),
    approved BOOLEAN NOT NULL,
    issuer TEXT NOT NULL,
    subject TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (set_id, version)
);
CREATE UNIQUE INDEX IF NOT EXISTS campaign_asset_single_approval
    ON catalog.campaign_asset_revision (set_id) WHERE approved;

CREATE TABLE IF NOT EXISTS catalog.campaign_asset_reference (
    set_id UUID NOT NULL,
    version BIGINT NOT NULL,
    asset_id UUID NOT NULL,
    asset_version BIGINT NOT NULL CHECK (asset_version > 0),
    licence_id UUID NOT NULL,
    evidence_id UUID,
    role TEXT NOT NULL CHECK (role IN ('PRIMARY', 'GALLERY')),
    approved BOOLEAN NOT NULL,
    CHECK (NOT approved OR evidence_id IS NOT NULL),
    PRIMARY KEY (set_id, version, asset_id),
    FOREIGN KEY (set_id, version) REFERENCES catalog.campaign_asset_revision(set_id, version)
);
